package com.offlinegemma.app

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.offlinegemma.app.ui.IconTile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** What a tap on "Semantic study search" is allowed to do. Kept pure so it can be unit-tested. */
enum class SemanticAction {
  NOTHING, INDEX, DOWNLOAD;

  companion object {
    /**
     * A tap must never restart a 485 MB download that is already finished or already running. Both
     * used to happen: a tap during the download re-queued the job and reset its progress to zero, and
     * a job that died after the last byte but before the rename left a complete partial file that no
     * tap could ever use again.
     */
    fun forTap(ready: Boolean, running: Boolean, downloaded: Boolean): SemanticAction = when {
      ready -> NOTHING        // already working
      running -> NOTHING      // a live job owns the file; starting another would replace it
      downloaded -> INDEX     // the file is here, only the index is missing
      else -> DOWNLOAD        // resume from whatever the partial file already holds
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit, onAbout: () -> Unit, onModelDeleted: () -> Unit) {
  val prefs = app.prefs
  val chat = app.chat
  val context = LocalContext.current
  var confirmModel by remember { mutableStateOf(false) }
  var confirmChats by remember { mutableStateOf(false) }
  var confirmKnowledge by remember { mutableStateOf(false) }
  // A release build cannot be written to with adb, so the pack is imported through the
  // system file picker (Downloads, Drive, a USB stick) and copied into the app's own folder.
  var importing by remember { mutableStateOf(false) }
  var importNote by remember { mutableStateOf<String?>(null) }
  // The embedder downloads and indexes in the background, so the row polls its state.
  var semanticTick by remember { mutableStateOf(0) }
  androidx.compose.runtime.LaunchedEffect(Unit) {
    while (true) { kotlinx.coroutines.delay(1500); semanticTick++ }
  }
  val embedderJob by WorkManager.getInstance(context)
    .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.uniqueName(ModelDownloadWorker.MODEL_EMBEDDER))
    .collectAsState(initial = emptyList())
  val embedder = embedderJob.firstOrNull()
  val embedderRunning = embedder?.state == WorkInfo.State.RUNNING ||
    embedder?.state == WorkInfo.State.ENQUEUED || embedder?.state == WorkInfo.State.BLOCKED
  // Re-read every tick so the row keeps moving while bytes arrive.
  val partBytes = if (semanticTick >= 0) Semantic.partFile(context).length() else 0L
  fun semanticNote(): String {
    val index = if (semanticTick >= 0) Semantic.progress else null
    val part = partBytes
    return when {
      // Indexing is the long, silent part: it has to say how far along it is.
      index != null -> "Indexing your study files... ${index.first} / ${index.second}"
      Semantic.isReady -> "On: your study files are searched by meaning."
      // The 485 MB download must be visible, or the tap looks like it did nothing.
      embedder?.state == WorkInfo.State.RUNNING -> {
        val pct = (part * 100 / Semantic.SIZE_BYTES).toInt()
        "Downloading the search model... $pct% (${formatBytes(part)} of ${formatBytes(Semantic.SIZE_BYTES)})"
      }
      embedderRunning -> "Waiting to download the search model..."
      embedder?.state == WorkInfo.State.FAILED ->
        embedder?.outputData?.getString(ModelDownloadWorker.KEY_ERROR) ?: "The download failed. Tap to retry."
      Semantic.isDownloaded(context) -> "Downloaded. Indexing your study files..."
      // Complete but not yet verified: a tap must retry the check, never start over.
      part >= Semantic.SIZE_BYTES -> "Downloaded. Finishing the check..."
      part > 0 -> "Paused at ${formatBytes(part)} of ${formatBytes(Semantic.SIZE_BYTES)}. Tap to resume."
      else ->
        "Off. Adds ${formatBytes(Semantic.SIZE_BYTES)}: searches your notes by meaning, not just matching words."
    }
  }
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  val pickPack = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    importing = true
    importNote = null
    scope.launch {
      val ok = withContext(Dispatchers.IO) {
        runCatching {
          context.contentResolver.openInputStream(uri)!!.use { input ->
            Knowledge.file(context).outputStream().use { out -> input.copyTo(out) }
          }
          Knowledge.isInstalled(context) && Knowledge.stats(context) != null
        }.getOrDefault(false)
      }
      if (!ok) Knowledge.file(context).delete()
      if (ok) Knowledge.markUserPack(context)
      chat.refreshKnowledge()
      importing = false
      importNote = if (ok) "Study files added." else "That file could not be read as a knowledge pack."
    }
  }
  // The student's own files, added here and searched with the study pack. The import itself runs in
  // ChatController, so it carries on if this screen is closed.
  val myFiles = remember(chat.myFilesVersion) { MyFiles.list(context) }
  var removeMine by remember { mutableStateOf<MyFiles.Info?>(null) }
  val pickMine = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
  ) { uris -> chat.addStudyFiles(uris) }
  val chatBytes = remember(chat.chats.size) { app.store.bytesUsed() }
  val ram = remember { ModelInfo.totalRamBytes(context) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Settings") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
      Section("Model")
      InfoRow(Icons.Rounded.Memory, prefs.model.label, if (app.gemma.isLoaded) "Running on: ${app.gemma.mode}" else "Not loaded")
      // One row per model. Downloading another model never removes the one already here, and each
      // can be deleted on its own, so trying a larger model cannot cost the working one.
      for (m in ChatModel.entries) {
        val here = ModelInfo.isDownloaded(context, m)
        // Advice, not permission: this phone may well run it (two identical phones disagree), so a
        // big model is offered with a warning instead of being withheld.
        val roomy = ModelInfo.roomyEnough(context, m)
        val running = prefs.model == m
        val note = when {
          here && running -> "Installed and running. ${m.speed}."
          here && !roomy -> "Installed, ${formatBytes(m.SIZE_BYTES)}. Bigger than this phone is comfortable with (${formatBytes(ram)}) — if it struggles, use E2B."
          here -> "Installed, ${formatBytes(m.SIZE_BYTES)}. ${m.speed}. Tap to use it."
          !roomy -> "Not installed · ${formatBytes(m.SIZE_BYTES)} · ${m.speed} · needs about ${formatBytes(m.minTotalRamBytes)}, this has ${formatBytes(ram)}"
          else -> "Not installed · ${formatBytes(m.SIZE_BYTES)} · ${m.speed}"
        }
        ActionRow(
          icon = when {
            running -> Icons.Rounded.CheckCircle
            else -> Icons.Rounded.Download
          },
          title = m.label + if (running) " — in use" else "",
          body = note,
          enabled = !chat.busy,
        ) {
          when {
            // Use it: swap the model and reload, keeping every other model on the phone.
            here && !running -> {
              prefs.model = m
              chat.loadModel()
            }
            !here -> ModelDownloadWorker.start(context, prefs.wifiOnly, m.name)
            else -> Unit
          }
        }
      }
      val runningModel = prefs.usableModel()
      if (ModelInfo.slow(context, runningModel)) {
        InfoRow(Icons.Rounded.Speed, "This phone is on the slow side", "${formatBytes(ram)} of memory. Answers come a few words a second, and long chats are summarised sooner.")
      }

      Section("Answers")
      InfoRow(Icons.Rounded.Build, "Defaults for new chats", "Each chat can change these for itself from the + button beside the message box.")
      SwitchRow(
        Icons.AutoMirrored.Rounded.MenuBook, "Study files",
        "Search the study material on this phone for every question.",
        prefs.studyFiles,
      ) { prefs.studyFiles = it }
      SwitchRow(Icons.Rounded.Build, "Tools (agent mode)", "Jonaki AI may search the web and test code to give better answers.", prefs.agent) { prefs.agent = it }
      SwitchRow(
        Icons.Rounded.Language, "Web search",
        "The only thing that uses the internet. Your question is sent to DuckDuckGo. Jina AI is used only when " +
          "DuckDuckGo fails or a page will not open.",
        prefs.webSearch,
      ) { prefs.webSearch = it }
      if (prefs.webSearch) JinaKeyRow(prefs)
      SwitchRow(
        Icons.Rounded.Psychology,
        "Think before answering",
        "For questions with numbers in them, Jonaki AI works the steps out first. Slower, but it gets sums right more often.",
        prefs.thinking,
      ) { prefs.thinking = it; chat.onThinkingChanged() }
      SwitchRow(
        Icons.Rounded.Science, "Interactive demos",
        "Live science demos with sliders in tutor answers." + if (ModelInfo.slow(context, prefs.usableModel())) " Slow on this phone (a few minutes each)." else "",
        prefs.demos,
      ) { prefs.demos = it }
      SwitchRow(
        Icons.Rounded.Build, "New agent (preview)",
        "Jonaki AI decides by itself when to search the study files, the web or the calculator, and checks its answer before showing it. Being tested.",
        prefs.harness,
      ) { prefs.harness = it }

      // What the agent remembers about the student (harness/Memory): shown, and deletable, here.
      var memory by remember { mutableStateOf(com.offlinegemma.app.harness.Memory.facts(context)) }
      Section("What Jonaki knows about me")
      if (memory.isEmpty()) {
        InfoRow(Icons.Rounded.Psychology, "Nothing yet", "When you tell Jonaki AI your class, your exam or your language, it remembers it here for later chats.")
      } else {
        memory.forEach { fact ->
          ActionRow(Icons.Rounded.Psychology, fact, "Tap to forget this") {
            com.offlinegemma.app.harness.Memory.remove(context, fact)
            memory = com.offlinegemma.app.harness.Memory.facts(context)
          }
        }
        ActionRow(Icons.Rounded.Build, "Forget everything", "Clears all of the above.") {
          com.offlinegemma.app.harness.Memory.clear(context)
          memory = emptyList()
        }
      }

      Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Translate, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
          Text("Answer language", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
          Text(
            if (prefs.answerBengali) "Jonaki AI always answers in Bengali (বাংলা)." else "Jonaki AI answers in English (or the language you write in).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        LanguagePill(prefs.answerBengali) { prefs.answerBengali = it }
      }

      Section("Voice")
      var voiceSheet by remember { mutableStateOf(false) }
      val current = app.prefs.voice?.let { n -> app.speaker.voices().firstOrNull { it.name == n } }
      ActionRow(
        Icons.Rounded.RecordVoiceOver,
        "Voice and speed",
        (current?.let { voiceLabel(it) } ?: "Automatic (best voice, matches the language)") + " · %.1f×".format(app.prefs.speechRate),
      ) { voiceSheet = true }
      if (voiceSheet) VoiceSheet(app, onDismiss = { voiceSheet = false })

      Section("Look")
      Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.DarkMode, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.size(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
          val options = listOf(ThemeChoice.SYSTEM to "Auto", ThemeChoice.LIGHT to "Light", ThemeChoice.DARK to "Dark")
          options.forEachIndexed { i, (choice, label) ->
            SegmentedButton(
              selected = prefs.theme == choice,
              onClick = { prefs.theme = choice },
              shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label) }
          }
        }
      }
      SwitchRow(Icons.Rounded.Palette, "Wallpaper colours", "Use your phone's colours instead of the app's.", prefs.dynamicColor) { prefs.dynamicColor = it }

      Section("Storage")
      InfoRow(Icons.Rounded.SdStorage, "Model file", formatBytes(app.gemma.modelFile.length()))
      InfoRow(Icons.Rounded.SdStorage, "Saved chats", "${chat.chats.size} chats · ${formatBytes(chatBytes)}")
      if (Knowledge.hasPack(context)) {
        val stats = remember(confirmKnowledge) { Knowledge.stats(context) }
        ActionRow(
          Icons.Rounded.MenuBook,
          "Study files",
          stats ?: "Your own notes are used when they match a question.",
          enabled = !chat.busy,
        ) { confirmKnowledge = true }
      } else {
        ActionRow(
          Icons.Rounded.MenuBook,
          if (importing) "Adding study files…" else "Add study files",
          importNote ?: "Choose a knowledge pack (.pack) to answer from your own notes, papers and books.",
          enabled = !importing,
        ) { pickPack.launch(arrayOf("*/*")) }
      }
      ActionRow(Icons.Rounded.Search, "Semantic study search", semanticNote(), enabled = !chat.busy) {
        when (SemanticAction.forTap(Semantic.isReady, embedderRunning, Semantic.isDownloaded(context))) {
          SemanticAction.NOTHING -> Unit
          SemanticAction.INDEX -> SemanticIndexWorker.start(context)
          // Everything else means bytes are still needed (none, some, or all-but-unverified). The job
          // resumes from the partial file, so this never starts 485 MB over.
          SemanticAction.DOWNLOAD ->
            ModelDownloadWorker.start(context, prefs.wifiOnly, ModelDownloadWorker.MODEL_EMBEDDER)
        }
      }
      ActionRow(Icons.Rounded.DeleteForever, "Delete all chats", enabled = chat.chats.isNotEmpty() && !chat.busy) { confirmChats = true }
      ActionRow(Icons.Rounded.DeleteForever, "Delete ${prefs.model.label}", "Frees ${formatBytes(prefs.model.SIZE_BYTES)}. Other installed models stay.", enabled = !chat.busy) { confirmModel = true }

      Section("My study files")
      ActionRow(
        Icons.Rounded.Add,
        chat.studyImport?.let { "Adding your files…" } ?: "Add your own files",
        chat.studyImport ?: chat.studyImportNote ?: ("Notes, books or papers (PDF, Word, PowerPoint, Excel, text), up to " +
          "${MyFiles.MAX_PAGES} pages or ${formatBytes(MyFiles.MAX_FILE_BYTES)} each. Jonaki AI searches them with the study files when you ask a question."),
        enabled = chat.studyImport == null,
      ) { pickMine.launch(Attachments.DOC_MIME_TYPES) }
      myFiles.forEach { f ->
        ActionRow(
          Icons.Rounded.Description,
          f.name,
          "${f.passages} passage${if (f.passages == 1) "" else "s"} · " +
            (if (f.chars < 1024) "${f.chars} characters" else "${formatBytes(f.chars.toLong())} of text") + " · tap to remove",
          enabled = !chat.busy && chat.studyImport == null,
        ) { removeMine = f }
      }

      Section("About")
      ActionRow(Icons.Rounded.AutoAwesome, "About and licences", "Version ${BuildConfig.VERSION_NAME}", onClick = onAbout)
    }
  }

  if (confirmChats) {
    AlertDialog(
      onDismissRequest = { confirmChats = false },
      title = { Text("Delete all chats?") },
      text = { Text("All ${chat.chats.size} saved chats and their pictures will be removed. This can't be undone.") },
      confirmButton = { TextButton(onClick = { chat.deleteAllChats(); confirmChats = false }) { Text("Delete all") } },
      dismissButton = { TextButton(onClick = { confirmChats = false }) { Text("Keep") } },
    )
  }
  removeMine?.let { f ->
    AlertDialog(
      onDismissRequest = { removeMine = null },
      title = { Text("Remove ${f.name}?") },
      text = { Text("Jonaki AI will stop using this file. The file on your phone is not touched.") },
      confirmButton = {
        TextButton(onClick = {
          chat.removeStudyFile(f.id)
          removeMine = null
        }) { Text("Remove") }
      },
      dismissButton = { TextButton(onClick = { removeMine = null }) { Text("Keep") } },
    )
  }
  if (confirmKnowledge) {
    AlertDialog(
      onDismissRequest = { confirmKnowledge = false },
      title = { Text("Remove your study files?") },
      text = { Text("Jonaki AI will stop using the reference passages you added. Your chats and the model stay. You can add them again from the computer.") },
      confirmButton = {
        TextButton(onClick = {
          confirmKnowledge = false
          Knowledge.file(context).delete()
          Knowledge.markRemoved(context)
          chat.refreshKnowledge()
        }) { Text("Remove") }
      },
      dismissButton = { TextButton(onClick = { confirmKnowledge = false }) { Text("Keep") } },
    )
  }
  if (confirmModel) {
    val victim = prefs.usableModel()
    // Only a model this phone can actually run is a valid fallback; a too-large file is not.
    val others = ChatModel.entries.filter { it != victim && ModelInfo.isUsable(context, it) }
    AlertDialog(
      onDismissRequest = { confirmModel = false },
      title = { Text("Delete ${victim.label}?") },
      text = {
        Text(
          "This frees ${formatBytes(victim.SIZE_BYTES)}. Your chats stay." +
            // Say plainly that the other model survives, since that is the whole point of the
            // per-model delete, and switch to it rather than leaving the app with nothing to run.
            if (others.isNotEmpty()) " ${others.joinToString(", ") { it.label }} stays on this phone and will be used instead."
            else " You need to download a model again to use Jonaki AI.",
        )
      },
      confirmButton = {
        TextButton(onClick = {
          confirmModel = false
          chat.unloadModel()
          ModelInfo.delete(context, victim)
          // Fall through to a model that is still usable; otherwise go back to setup.
          val next = others.firstOrNull()
          if (next != null) {
            prefs.model = next
            chat.loadModel()
          } else {
            onModelDeleted()
          }
        }) { Text("Delete") }
      },
      dismissButton = { TextButton(onClick = { confirmModel = false }) { Text("Keep") } },
    )
  }
}

@Composable
private fun Section(title: String) {
  Text(
    title.uppercase(),
    Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 6.dp),
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    letterSpacing = 0.8.sp,
  )
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, body: String) {
  Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    IconTile(icon, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp)
    Spacer(Modifier.size(16.dp))
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

/**
 * The user's own Jina AI key. With it, Jina search runs only when DuckDuckGo fails or finds nothing;
 * without it only Jina's page reader is used (free, slower limit). Shown masked once saved.
 */
@Composable
private fun JinaKeyRow(prefs: Prefs) {
  var draft by remember { mutableStateOf("") }
  val saved = prefs.jinaKey
  Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
    IconTile(Icons.Rounded.Key, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp)
    Spacer(Modifier.size(16.dp))
    Column(Modifier.weight(1f)) {
      Text("Jina AI key (optional)", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        if (saved.isBlank()) "Backup search, used only when DuckDuckGo fails or finds nothing. Get a free key at jina.ai and paste it here."
        else "Saved (…${saved.takeLast(4)}). Used only when DuckDuckGo fails or finds nothing.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (saved.isBlank()) {
        Spacer(Modifier.size(8.dp))
        OutlinedTextField(
          value = draft,
          onValueChange = { draft = it.trim() },
          singleLine = true,
          placeholder = { Text("jina_…") },
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
          modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { prefs.jinaKey = draft; draft = "" }, enabled = draft.length >= 10) { Text("Save key") }
      } else {
        TextButton(onClick = { prefs.jinaKey = "" }) { Text("Remove key") }
      }
    }
  }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
      .heightIn(min = 56.dp)
      .padding(horizontal = 24.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconTile(icon, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp)
    Spacer(Modifier.size(16.dp))
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.size(12.dp))
    Switch(checked = checked, onCheckedChange = null)
  }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, body: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
  val alpha = if (enabled) 1f else 0.4f
  Row(
    Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconTile(icon, MaterialTheme.colorScheme.primary, size = 40.dp, iconSize = 20.dp, alpha = alpha)
    Spacer(Modifier.size(16.dp))
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
      body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
  }
}
