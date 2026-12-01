package com.offlinegemma.app

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Channel
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Holds the loaded Gemma model (app-wide, so turning the phone never reloads it)
 * and the one open conversation.
 */
class GemmaEngine(private val context: Context, private val prefs: Prefs) {

  /** The file and window of whichever model the user chose. Read at load time, not cached. */
  val model: ChatModel get() = prefs.model
  val modelFile: File get() = ModelInfo.file(context, model)

  /**
   * How many tokens (word pieces) the model can hold. The larger model carries a smaller window:
   * its weights are ~1 GB bigger, and weights plus KV cache must fit in the same process. A phone
   * below the recommended RAM halves the window.
   */
  val maxTokens: Int
    get() = model.maxTokens.let { if (ModelInfo.slow(context, model)) it / 2 else it }

  private var engine: Engine? = null
  private var conversation: Conversation? = null

  /** The side conversation a oneShot is running right now, so Stop can cancel it too. */
  @Volatile private var side: Conversation? = null
  private val lock = Mutex()

  /** Which mode actually loaded, e.g. "GPU + image + audio". */
  var mode: String = ""
    private set

  val isLoaded: Boolean get() = engine != null
  val canSee: Boolean get() = "image" in mode
  val canHear: Boolean get() = "audio" in mode

  /** Tokens used by the open conversation so far. */
  val tokensUsed: Int get() = runCatching { conversation?.getTokenCount() ?: 0 }.getOrDefault(0)

  /**
   * Loads the model on a background thread. Tries the fastest setup first and
   * falls back, as LiteRT-LM's Android guide asks: GPU+media -> CPU+media -> CPU text-only.
   */
  suspend fun load(): String = lock.withLock { withContext(Dispatchers.IO) { loadLocked() } }

  private fun loadLocked(): String {
    engine?.let { return mode }
    require(modelFile.exists()) { "Model file not found at ${modelFile.path}" }
    // No total-RAM refusal here. One 7.56 GB phone was made unusable by E4B and an identical 7.56 GB
    // phone runs it steadily, so the phone's own memory behaviour at load time is the only honest
    // judge. If it cannot be held, `initialize()` fails and the user gets a sentence, not a kill.
    if (!ModelInfo.roomyEnough(context, model)) Log.i(
      TAG,
      "${model.label} is above this phone's comfortable memory (${formatBytes(ModelInfo.totalRamBytes(context))}); " +
        "trying anyway, the phone decides",
    )
    val cache = context.cacheDir.path
    // MTP speculative decoding: the model drafts several tokens per step and verifies them, which is
    // the biggest lever on decode speed. ADAPTIVE, not ON, so it turns itself off if this GPU turns
    // out to decode slower with it (LiteRT-LM measures; backends without adaptive behave like ON).
    val mtp = SpeculativeDecodingConfig(mode = SpeculativeDecodingMode.ADAPTIVE)
    val attempts = listOf(
      "GPU + image + audio" to EngineConfig(
        modelPath = modelFile.path, backend = Backend.GPU(), visionBackend = Backend.GPU(),
        audioBackend = Backend.CPU(), maxNumTokens = maxTokens, cacheDir = cache,
        speculativeDecodingConfig = mtp,
      ),
      "CPU + image + audio" to EngineConfig(
        modelPath = modelFile.path, backend = Backend.CPU(), visionBackend = Backend.CPU(),
        audioBackend = Backend.CPU(), maxNumTokens = maxTokens, cacheDir = cache,
        speculativeDecodingConfig = mtp,
      ),
      "CPU text-only" to EngineConfig(
        modelPath = modelFile.path, backend = Backend.CPU(), maxNumTokens = maxTokens, cacheDir = cache,
        speculativeDecodingConfig = mtp,
      ),
    )
    // Phones under the recommended memory: the audio part plus an image answer did not fit (a 4 GB
    // phone was closed for LOW_MEMORY while answering about a photo). There, keep pictures and leave
    // audio out; voice still works through the phone's own speech recognition.
    //
    // This must be about the *phone*, not about the model being big for it: keyed on the model's
    // recommendation, E4B on a 7.5 GB phone silently lost audio ("GPU + image"), so talk mode would
    // have stopped hearing anything. E4B on this moto loads perfectly well with audio.
    val tightPhone = ModelInfo.totalRamBytes(context) < ModelInfo.DEFAULT.recommendedRamBytes
    val tried = if (tightPhone) {
      listOf(
        "GPU + image" to EngineConfig(
          modelPath = modelFile.path, backend = Backend.GPU(), visionBackend = Backend.GPU(),
          maxNumTokens = maxTokens, cacheDir = cache, speculativeDecodingConfig = mtp,
        ),
        // Pictures on the processor when the GPU cannot hold them. Without this, a phone under 8 GB
        // whose GPU failed fell straight to text-only and could not read a photo at all (the
        // emulator is such a phone). Audio stays out, as on the GPU, for the same memory reason.
        "CPU + image" to EngineConfig(
          modelPath = modelFile.path, backend = Backend.CPU(), visionBackend = Backend.CPU(),
          maxNumTokens = maxTokens, cacheDir = cache, speculativeDecodingConfig = mtp,
        ),
      ) + attempts.filter { "audio" !in it.first }
    } else attempts
    // Best mode first, skipping the ones that already failed on this phone for this model and app
    // version — and one that the process died in twice while loading it ([LoadPlan]).
    val scope = LoadPlan.scope(model.name, BuildConfig.VERSION_CODE)
    val interrupted = prefs.loadingMode
    if (interrupted != null) {
      Log.w(TAG, "The app died while loading '$interrupted'")
      if (interrupted.startsWith("$scope|")) {
        prefs.failedModes = LoadPlan.recordInterrupted(prefs.failedModes, scope, interrupted.removePrefix("$scope|"))
      }
      prefs.loadingMode = null
    }
    val names = LoadPlan.order(tried.map { it.first }, prefs.failedModes, scope)
    val ordered = names.mapNotNull { n -> tried.firstOrNull { it.first == n } }
    Log.i(TAG, "load order: $names")
    var lastError: Throwable? = null
    for ((name, config) in ordered) {
      val candidate = Engine(config)
      try {
        val start = System.currentTimeMillis()
        prefs.loadingMode = "$scope|$name"
        candidate.initialize()
        prefs.loadingMode = null
        prefs.failedModes = LoadPlan.recordLoaded(prefs.failedModes, scope, name)
        engine = candidate
        mode = name
        prefs.lastMode = name
        // Prefill the system prompt once at open instead of re-reading it on every turn, and keep
        // reasoning out of the KV cache so thinking does not eat the context window.
        @OptIn(ExperimentalApi::class)
        run { ExperimentalFlags.filterChannelContentFromKvCache = true }
        conversation = candidate.createConversation(config(SYSTEM, emptyList()))
        Log.i(TAG, "Model loaded in ${(System.currentTimeMillis() - start) / 1000.0} s using $name")
        return name
      } catch (t: Throwable) {
        Log.w(TAG, "Load failed with $name, trying next", t)
        prefs.loadingMode = null
        prefs.failedModes = LoadPlan.recordFailure(prefs.failedModes, scope, name)
        lastError = t
        runCatching { candidate.close() }
      }
    }
    throw IllegalStateException("Could not load model: ${lastError?.message}", lastError)
  }

  /**
   * Starts a fresh conversation that already "remembers" [history]
   * (used for New chat, opening a saved chat, regenerate and compacting).
   */
  suspend fun startChat(
    history: List<Message>,
    extraSystem: String = "",
    think: Boolean = false,
    numeric: Boolean = false,
  ) = lock.withLock {
    withContext(Dispatchers.IO) {
      val e = engine ?: return@withContext
      runCatching { conversation?.close() }
      conversation = null
      thinking = think
      Log.i(TAG, "conversation: thinking=$think budget=${if (think) THINKING_BUDGET else 0} numeric=$numeric")
      val system = if (extraSystem.isBlank()) SYSTEM else "$SYSTEM\n\n$extraSystem"
      conversation = try {
        e.createConversation(config(system, history, think, numeric))
      } catch (t: Throwable) {
        // History too long or broken: start empty rather than leaving no chat at all.
        Log.w(TAG, "History did not fit; starting empty", t)
        e.createConversation(config(system, emptyList(), think, numeric))
      }
    }
  }

  /** True while the model is allowed to reason before answering (see [startChat]). */
  @Volatile private var thinking = false

  /** The reasoning of the current answer, when thinking is on. Never shown as answer text. */
  val lastThought = StringBuilder()

  /**
   * "prefill=…ms decode=…ms" for the most recent round, so a slow answer can be attributed instead of
   * guessed at. Prefill grows with the prompt; decode grows with the reply.
   */
  @Volatile var lastRoundTiming: String = ""

  /** Called with reasoning pieces as they arrive, for an optional "Thinking…" indicator. */
  var onThought: ((String) -> Unit)? = null

  /** Sends one user turn (text plus optional pictures / voice). Returns the answer piece by piece. */
  fun send(
    text: String,
    images: List<ByteArray> = emptyList(),
    audio: List<ByteArray> = emptyList(),
    think: Boolean = thinking,
    maxTokens: Int? = null,
  ): Flow<String> {
    val parts = buildList<Content> {
      images.forEach { add(Content.ImageBytes(it)) }
      audio.forEach { add(Content.AudioBytes(it)) }
      add(Content.Text(text))
    }
    lastThought.clear()
    val filter = if (think) ReasoningFilter() else null
    var visible = 0
    // Where the wall time in a round actually goes. Until now "model=17 s" was one number, so the
    // only way to argue about it was arithmetic on log timestamps — and prefill versus decode is the
    // whole question: prefill scales with the PROMPT (which we control), decode with the ANSWER
    // (which we mostly do not). Time to first token is the prefill + setup cost; everything after it
    // is decode, and dividing by the pieces gives tok/s.
    val startedAt = System.currentTimeMillis()
    var firstTokenAt = 0L
    val promptChars = text.length
    // Thinking is switched per message, so the conversation does not have to be rebuilt (and its
    // whole history re-read) just to reason about one question.
    // The stream holds the engine lock for as long as it runs. A side call (oneShot, an exam
    // explanation, a figure check) used to close the open conversation in the middle of a chat answer,
    // because only oneShot took the lock; now it waits until the answer has finished.
    return flow {
     lock.withLock {
      val chat = checkNotNull(conversation) { "Model not loaded yet" }
      emitAll(chat.sendMessageAsync(
      Contents.of(parts),
      maxOutputToken = maxTokens ?: if (think) MAX_OUTPUT_THINKING else MAX_OUTPUT,
      // Only sent when reasoning is actually wanted. Passing a config with enableThinking=false on
      // a conversation that declares a `thought` channel made the whole reply arrive on the channel
      // with an empty text body, so the answer rendered as nothing at all.
      thinkingConfig = if (think) {
        ThinkingConfig(enableThinking = true, thinkingTokenBudget = THINKING_BUDGET)
      } else null,
    )
      // Reasoning and the answer are one stream: the runtime sends the reasoning on the `thought`
      // channel with the "<channel|>" marker inside it, then the rest of the answer as message text.
      // Feeding only the body lost every thinking answer, because the marker never appears there.
      // The channel text is fed first, in order, so the marker is seen and the answer is released.
      .map { msg ->
        if (firstTokenAt == 0L) firstTokenAt = System.currentTimeMillis()
        val thought = if (think) msg.channels[THOUGHT_CHANNEL].orEmpty() else ""
        if (thought.isNotBlank()) {
          // The work panel shows the reasoning only, not the answer that follows the marker.
          val reasoning = thought.substringBefore(END_MARKER)
          if (reasoning.isNotBlank()) {
            lastThought.append(reasoning)
            Log.i(TAG, "thought +${reasoning.length} chars (total ${lastThought.length})")
            onThought?.invoke(reasoning)
          }
        }
        val piece = filter?.feed(thought + msg.toString()) ?: msg.toString()
        visible += piece.length
        piece
      }
      .filter { it.isNotEmpty() }
      // Diagnostic: raw = characters received, visible = what reached the answer. A thinking turn
      // with visible = 0 is the empty-bubble bug; body/tail show where the answer really was.
      .onCompletion {
        val doneAt = System.currentTimeMillis()
        val ttft = if (firstTokenAt > 0) firstTokenAt - startedAt else -1L
        val decodeMs = if (firstTokenAt > 0) doneAt - firstTokenAt else -1L
        // Prefill (scales with the prompt we build) versus decode (scales with the answer).
        // A rough 4 chars/token is enough to tell which one dominates; the point is the split, not
        // an exact token count.
        val approxTokens = visible / 4
        val tps = if (decodeMs > 0) "%.1f".format(approxTokens * 1000.0 / decodeMs) else "-"
        Log.i(
          TAG,
          "round: prefill=${ttft}ms decode=${decodeMs}ms ~${approxTokens}tok ${tps}tok/s " +
            "prompt=${promptChars}ch answer=${visible}ch think=$think",
        )
        lastRoundTiming =
          "prefill=${ttft}ms decode=${decodeMs}ms ${tps}tok/s prompt=${promptChars}ch answer=${visible}ch"
        if (think) Log.i(TAG, "reply: raw=${filter?.raw ?: 0} visible=$visible thought=${lastThought.length}" +
          if (visible == 0 && filter != null) " body=<${filter.held().take(160)}> tail=<${lastThought.takeLast(160)}>" else "")
      })
     }
    }.flowOn(Dispatchers.IO)
  }

  /**
   * Holds back the reasoning half of a thinking reply. The stream is "reasoning<channel|>answer"
   * (channel text first, then the body), delivered in pieces, so this emits only the answer and
   * only once it has begun.
   */
  private class ReasoningFilter {
    private val buf = StringBuilder()
    private var cut = 0
    private var emitted = 0

    /** Characters received from the model, reasoning included. */
    val raw: Int get() = buf.length

    fun feed(piece: String): String {
      buf.append(piece)
      val marker = END_MARKER
      val i = buf.lastIndexOf(marker)
      if (i >= 0) cut = maxOf(cut, i + marker.length)
      if (cut == 0 || buf.length <= emitted) return ""
      val from = maxOf(emitted, cut)
      if (from >= buf.length) { emitted = buf.length; return "" }
      emitted = buf.length
      return buf.substring(from)
    }

    /** Everything still held back, for diagnostics only. Never shown as the answer. */
    fun held(): String = if (buf.length <= emitted) "" else buf.substring(emitted)
  }

  /**
   * One-off question in a throwaway conversation (used to summarise old messages, or to ask what an
   * audio clip said before searching the study files with it).
   * The open chat is closed first: the engine holds one conversation at a time.
   */
  suspend fun oneShot(
    prompt: String,
    maxOutput: Int = 220,
    image: ByteArray? = null,
    audio: ByteArray? = null,
    /** The background instruction for this one call; null keeps the defaults below. */
    role: String? = null,
    /** The longest this side call may run before it is cancelled. */
    timeoutMs: Long = ONE_SHOT_TIMEOUT_MS,
  ): String = lock.withLock {
    withContext(Dispatchers.IO) {
      val e = engine ?: return@withContext ""
      runCatching { conversation?.close() }
      conversation = null
      val role = role ?: when {
        audio != null -> "You write down what a short voice recording says, word for word."
        image != null -> "You check pictures for a textbook."
        else -> "You summarise conversations briefly."
      }
      val temp = e.createConversation(
        ConversationConfig(
          systemInstruction = Contents.of(role),
          samplerConfig = SAMPLER,
          maxOutputToken = maxOutput,
        ),
      )
      // A side call is stoppable (Stop cancels it like the chat) and cannot hang a turn: a watchdog
      // cancels it after [timeoutMs]. A cancelled or failed call answers "", which every caller already
      // treats as "no answer".
      side = temp
      val watchdog = java.util.Timer("oneShot-watchdog", true).apply {
        schedule(object : java.util.TimerTask() { override fun run() { runCatching { temp.cancelProcess() } } }, timeoutMs * TestClock.scale)
      }
      try {
        val parts = buildList {
          if (audio != null) add(Content.AudioBytes(audio))
          if (image != null) add(Content.ImageBytes(image))
          add(Content.Text(prompt))
        }
        runCatching {
          if (parts.size > 1) temp.sendMessage(Contents.of(parts)).toString()
          else temp.sendMessage(prompt).toString()
        }.onFailure { Log.w(TAG, "oneShot ended early: ${it.message}") }.getOrDefault("")
      } finally {
        watchdog.cancel()
        side = null
        runCatching { temp.close() }
      }
    }
  }

  /**
   * Raw engine access for the agent harness (and its device spike). Runs [block] under the engine
   * lock on the IO thread, after closing the open chat — the caller owns any conversation it makes and
   * must close it; the chat is rebuilt by the caller afterwards, as with [oneShot].
   */
  internal suspend fun <T> withEngine(block: suspend (Engine) -> T): T? = lock.withLock {
    withContext(Dispatchers.IO) {
      val e = engine ?: return@withContext null
      runCatching { conversation?.close() }
      conversation = null
      block(e)
    }
  }

  /** "Stop" button. */
  fun stop() {
    runCatching { conversation?.cancelProcess() }
    // Also the side call in progress (planner, sufficiency check, compaction): Stop used to leave
    // those running, so the "stopped" turn kept the phone busy for up to a minute.
    runCatching { side?.cancelProcess() }
  }

  fun close() {
    runCatching { conversation?.close() }
    runCatching { engine?.close() }
    conversation = null
    engine = null
    mode = ""
  }

  private fun config(system: String, history: List<Message>, think: Boolean = false, numeric: Boolean = false) = ConversationConfig(
    systemInstruction = Contents.of(system),
    initialMessages = history,
    samplerConfig = if (numeric) SAMPLER_PRECISE else SAMPLER,
    // Reasoning goes to its own channel, so it can never leak into the answer or the TTS.
    //
    // Declaring this always looked harmless (a place to put reasoning that thinking was supposed to
    // switch off) and it is not: with `enableThinking = false` the model still wrote to the channel,
    // so reasoning was paid for and hidden. Getting rid of the channel for normal answers made the
    // reasoning spill into the visible text instead — worse to read. So the channel stays, and the
    // rule is now "if this model reasons, let thinking be on and show it": see ChatController.
    channels = listOf(Channel(THOUGHT_CHANNEL, "<|channel>thought\n", "<|channel|>")),
    thinkingConfig = ThinkingConfig(
      enableThinking = think,
      // A budget keeps a hard sum from thinking forever on a phone that decodes ~5 tokens/s.
      thinkingTokenBudget = if (think) THINKING_BUDGET else 0,
    ),
    // Explicit ceiling: the default was cutting long Bengali answers short mid-sentence.
    // With thinking on, the reasoning tokens come out of this same allowance.
    maxOutputToken = if (think) MAX_OUTPUT_THINKING else MAX_OUTPUT,
  )

  companion object {
    private const val TAG = "GemmaEngine"
    /**
     * Sampling for normal answers. temperature 1.0 / topK 64 was too hot for a 4B model writing
     * Bengali: it slipped whole words and even inverted a negation ("সবুজ অঙ্গসমূহে বাদে সংঘটিত
     * হয়" — "occurs except in green organs"), and the planner invented "সালোকসংশ্লেষণারক্ষ" for
     * সালোকসংশ্লেষণ. 0.7 keeps the answer varied but makes it copy words it actually knows.
     */
    private val SAMPLER = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.7)

    /**
     * Sampling for arithmetic. At temperature 1.0 the model duplicated a digit inside its own working
     * ("৯৮০০" written as "৯৮৮০০") and then computed from the typo. A low temperature makes it copy
     * the numbers it was given instead of re-rolling them.
     */
    private val SAMPLER_PRECISE = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.4)

    /** The channel the chat template writes reasoning to. */
    const val THOUGHT_CHANNEL = "thought"
    private const val END_MARKER = "<channel|>"

    /**
     * Reasoning allowance per answer when thinking is on (it is slow: ~5 tokens/s on this phone).
     * At 256 the model was cut off exactly as it started writing the answer, and the runtime then
     * ended the turn: every thinking answer came back empty ("reply: visible=0"). 512 lets the
     * reasoning reach the answer.
     */
    const val THINKING_BUDGET = 512

    /** Output ceilings. Reasoning tokens come out of the same budget, so thinking needs more room. */
    const val MAX_OUTPUT = 2048
    const val MAX_OUTPUT_THINKING = 2048

    /** Side calls are short questions (YES/NO, a query, a summary); none needs more than this. */
    const val ONE_SHOT_TIMEOUT_MS = 90_000L

    const val SYSTEM =
      "You are Jonaki AI, an offline assistant created and developed by Monarul Islam " +
        "(GitHub: Monarul007), an AI enthusiast whose website is https://monarul.pro.bd. You run " +
        "entirely on the user's phone using Google's Gemma model through LiteRT-LM. " +
        "Answer questions about yourself ONLY when the user actually asks who you are, who made " +
        "you, which model you use, or who the developer is; never mention your creator or your " +
        "website unprompted, and never open an ordinary answer with your name or origin. " +
        "Never claim to be Gemini, ChatGPT, Claude or a Google assistant; Google provides the " +
        "underlying Gemma model, but this app is not made by Google. " +
        "Keep answers short and clear. Never reply that you have no information or cannot browse: " +
        "look it up with the tools; if they fail or there is no internet, answer from your own " +
        "knowledge and say it may be out of date. Do the task with sensible defaults. Ask the user " +
        "a question only when it is truly impossible to continue."

    // The PC agent's voice line (agent.py build_system_prompt). On the phone it rides along only with
    // voice messages: in the fixed system prompt, Gemma started typed answers with "I hear you!".
    const val VOICE_RULE = "You can see images and hear audio. An attached audio clip is the user speaking " +
      "to you: reply to what they said, and never claim you cannot hear."
  }
}
