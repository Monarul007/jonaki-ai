# AGENTS.md — orientation for coding agents

**What this repo is:** the Android app for **Jonaki AI**, an offline chat app that runs
Google's Gemma 4 E2B model on the phone (Kotlin + Jetpack Compose + LiteRT-LM).

**Scope:** this repository is the Android app only. The desktop Python app (`serve.py`,
`agent.py`, `chat.html`, `anthropic_bridge.py`, `figures.py`, `tts.py`) lives in the same
workspace on the original machine but is **not in this git repository**. `KNOWLEDGE.md`
documents both sides so you are not starting from zero.

Read in this order: `README.md` → this file → `KNOWLEDGE.md` → `PLAN.md` / `INSTALL.md`.

---

## Build, test, install

Requirements: JDK 17, Android SDK platform 36, build-tools 36.

```powershell
# local.properties is gitignored. Point it at the local SDK, or export ANDROID_HOME.
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest     # ParsersTest, FiguresTest, SpeechTest
.\gradlew.bat :app:assembleRelease       # R8; signs only if the release key is present
```

- Debug id: `com.offlinegemma.app.dev` (label “Jonaki AI Dev”), installs next to the real app.
- Release id: `com.offlinegemma.app`.
- On MIUI, `adb install` fails with `INSTALL_FAILED_USER_RESTRICTED` while the screen is locked.
  Wake it first. Reliable path:
  ```powershell
  adb push app\build\outputs\apk\debug\app-debug.apk /data/local/tmp/jonaki-dev.apk
  adb shell pm install -r /data/local/tmp/jonaki-dev.apk
  ```
- The release key is **not** in the repo. Without
  `~/.android-keys/offlinegemma.properties` (+ `.jks`) or `OFFLINEGEMMA_KEY_PROPS`, release
  output is unsigned and cannot update an installed release app.

Never commit: `local.properties`, `*.jks`, `*.keystore`, `keystore.properties`,
`signing.properties`, `*.apk`, `*.aab`, `*.litertlm`, build output or the model cache.

## Commit messages: NO agent attribution

**Hard rule. Never add a co-author, "generated with", or any other attribution line to a commit
message.** The commit is attributed to the person who owns the repo, and to nobody else.

Do not write any of these:

```
Co-authored-by: <any agent, bot, or tool>
Generated with <tool>
<noreply@...>
```

A commit message is the subject line, a blank line, and the body. Nothing after the body. This applies
to every commit, amend, rebase, cherry-pick and squash — if a tool inserts attribution automatically,
remove it before the commit is created. A HUMAN co-author is fine; the ban is on attributing the work
to an agent.

Enforced: `sh tools/install-hooks.sh` installs `.git/hooks/commit-msg`, which rejects such a message
(exit 1) before the commit exists. Run it once per clone — `.git/hooks` is not versioned.

The history was rewritten once to remove 46 such lines; do not reintroduce them.

---

## Library books

To add a textbook to the Library (the `:explainer` module), follow `tools/book/HOW-TO-ADD-A-BOOK.md`.

## Architecture at a glance

| Area | File(s) |
|---|---|
| Model load/inference | `GemmaEngine.kt` (GPU+vision+audio → CPU+media → CPU text fallback, remembers the working mode) |
| Chat/brain | `ChatController.kt` (streaming, stop, saved chats, tutor, tools, compaction) |
| Screens | `MainActivity.kt`, `ChatScreen.kt`, `Composer.kt`, `TalkScreen.kt`, `SettingsScreen.kt`, `AboutScreen.kt` |
| Camera | **`CameraCapture.kt`** (in-app CameraX preview/shutter/flip) |
| Keep-alive | `Capture.kt` (`KeepAliveService`, only for photo/file pickers) |
| Attachments | `Attachments.kt` (photo scaling, PDF/Office text), `Viewer.kt` |
| Model download | `ModelInfo.kt` (pinned URL/size/SHA-256), `ModelDownloadWorker.kt`, `DownloadScreen.kt` |
| Tutor | `Tutor.kt`, `AnswerView.kt`, `Figures.kt`, `FigureView.kt`, `DemoView.kt` |
| Tools | `Tools.kt` (`<tool_call>` text protocol, web search/fetch) |
| Voice | `Speaker.kt`, `VoiceSheet.kt`, `VoiceDetector.kt`, `TalkController.kt` |
| Sandboxed code | `JsRunner.kt` (WebView, no network/file access) |
| Persistence | `ChatStore.kt` (JSON files inside the app), `Settings.kt` (prefs) |
| Exam mode | `ExamScoring.kt` (grading/mocks, pure), `Exams.kt` (exam.pack reader), `ExamAttempt.kt` (saved attempts), `ExamController.kt` (state/timer), `ExamMode.kt` (screens) |

State lives in `App` (app-wide `GemmaEngine`, `ChatController`, `Speaker`, `TalkController`), so
rotation/screens never reload the 2.6 GB model.

---

## Agent harness (`harness/`, behind Settings → "New agent (preview)", `prefs.harness`)

Claude Code's loop on the phone. The AI decides each step; the app only guards.

| Piece | File | Role |
|---|---|---|
| Model contract | `Model.kt` | `ModelPort`/`ModelSession`: open(system, history, tools) → send(input) → text or tool calls. No LiteRT types, so the loop is JVM-testable. |
| LiteRT adapter | `LiteRtModel.kt` | NATIVE tool calling (`ConversationConfig.tools`, `automaticToolCalling = false`, `Content.ToolResponse`). One conversation per turn, reused across steps. |
| Loop | `AgentLoop.kt` | send → run tool calls (PreTool hooks, 45 s limit, PostTool hooks) → send results → … ≤ 6 steps → Stop hooks → ≤ 2 hidden fix rounds (a much shorter rewrite is rejected). `cancel()` for Stop. |
| Tools | `CoreTools.kt` | study_search, web_search (reads top 2 pages), web_fetch, calculate, run_code, read_page (OCR lines), read_document (full text), todo_write, memory_update. Tools never throw: failures are results the model reads. |
| Hooks | `Hooks.kt` | OfflineGuard, DuplicateGuard, ResultBudget (PreTool/PostTool); EmptyAnswer, MathHook (MathCheck), CitationHook ([n] must exist), LanguageHook (Bengali question → Bengali answer) (Stop). Structure only — no subject words. |
| Sources | `ToolKit.kt` `SourceBook` | One numbering per turn; [n] always links to the page read as [n]. |
| Prompt, context, memory | `Context.kt` | `PromptBuilder` (identity + tool guidance + date/online/language/voice + memory + digest), `ContextManager.split` (newest turns to ≤ 40% of the window, and **what it cut**), `Digest` (cached summary of the cut turns), `Memory` (`files/memory.md`, shown in Settings). |
| Side jobs | `SubAgent.kt` | Short jobs (a plan, a verdict, a compaction digest): own role, own budget, **no tools**, serial behind a mutex, and it always restores the caller's chat in a `finally` — even when the job throws. |
| Text protocol | `TextProtocol.kt` | Fallback when the runtime reports no native call: a `<tool_call>{"name":…,"arguments":{…}}</tool_call>` written as text is executed. Any offered tool name; argument lists stay lists; markup stripped from the answer. |
| Bridge | `ChatController.runHarnessTurn` | Streams to screen + speaker, tool chips, sources, checklist; `resumeModel()` after. Code-test turns still use the old path. |

Bench: `JONAKI_HARNESS=1 python -I evals/run_evals.py …` (0 = old pipeline); `JONAKI_OCR=0` benches the
model's own vision with no text reading. Trace: `adb logcat -s AgentStep` (OPEN / STEP n / TOOL / HOOK /
FIX / LIMIT / TEXT / COMPACT / SUBAGENT).

Phase-0 findings (the spike was deleted once these were known): native tool calls are correct for
calculate / study_search (Bengali) / web_search and absent for a poem; `Conversation.clone()` is
isolated but doubles KV memory, so it is not used; `ResponseFormat.json` needs `enableResponseFormat = true`.

### Things that cost a session to learn

- **Vision is capped at ~2500 patches** (a 2208×2800 page arrives as 672×864). Bengali script, Bengali
  digits and `²³⁵U` read fine at that size; a dense multiple-choice option grid can be missed. So a photo
  goes to the model first and `read_page` runs Tesseract **on demand** (once per turn) when the model
  asks. OCR on every turn cost ~1300 prompt characters and made the prefill fail on this GPU.
  (That is the harness. The default path changed in 1.0.27, next point.)
- **Printed Bengali: read first, then answer (default path, 1.0.27, `PageRead.kt`).** Measured on the
  Xiaomi with a real NCTB page: the model's eyes garble Bengali words ("ব্যাপন" → "বাগণ", a crop did not
  help); Tesseract reads the words but garbles small marks ("NH₃" → "NH,", "HCl" → "HCI", "৩." → "©.",
  "100° C" → "100” 0 ”"); the model copying a SHORT close-up strip blind gets the marks right and
  changes Bengali words. So: OCR on every photo (dropped when its confidence < 55 on a seeing phone —
  handwriting) → focus step picks the asked lines → blind close-up copy merged word by word
  (`PageRead.merge`: Bengali words from OCR, everything else from the copy; shown the OCR text first,
  the model just echoed it) → those lines are the question for study search, answer key and web
  (one search per question, as printed). Number work (`CALC: YES` or mostly digits) skips the web and
  goes to `WorkedSteps`; an answer that never states the computed result is replaced by the
  calculator's steps. `LoopGuard` stops a reply repeating itself ("1111…"). Photo turns take ~90–110 s.
- **Photo test set (`evals/photo_set.json`, `evals/run_photo_set.py`).** 18 cases, right answers in
  `expect`, mark by hand. The owner's own photos are `private:` (kept out of git; locally in
  `D:\practice\litert-lm\private_photos`, set `JONAKI_PRIVATE_PHOTOS`). Phone run 2026-12-01: 3 right /
  4 partly / 11 wrong → 6 / 7 / 5 after the item rules in `PageRead.focus` (a number in the instruction
  picks the page's own item; a question keeps its options; bracketed labels are parts/options; untagged
  picks are widened too), clean reader numbers kept over the copy's, and the handwriting word test only
  below confidence 70. What is left is mostly the model's own facts (MCQ keys), "10 °C", and readings too
  poor to use. The CPU emulator is too slow for photos (first word > 3 min); `JONAKI_SLOW=4` stretches
  the limits there (`TestClock`), but use the phone.
  Where `expect` and the study pack disagree, the pack wins (the owner confirmed 2026-12-01: Iqbal for
  the two-nation theory, 5 emergencies). Each photo question is matched to its pack answer key
  (`Adjudicator.matches`/`enforceEach`): "honorary" and the camera copy's question 5 went from wrong to right.
  An option named with another option's letter is relabelled from its words (`Adjudicator.fixLetters`).
  Phone run of 1.0.28 + these (2026-12-01): 8 right / 7 partly / 3 wrong. Left: handwriting (essay,
  Tagore), the neutron count (answers 235), "10 °C" and NH₃ reversed on the full chem page, Golan (no key,
  web says Saudi Arabia), and option lines the reader garbles beyond matching ("(9) 8 () 4").
  After that: Tesseract reads a two-column option grid column by column (the right column comes after
  the last question), so `PageRows` rebuilds rows from line boxes; and `PageRead.keepNumbers` puts back a
  question's "100°C" that the answer copied as "10°C". The neutron count is right since. Photo handoff:
  `docs/HANDOFF-2026-12-01.md`.
- **Tool choices and the student's own files (1.0.31).** Each chat has chips above the message box
  (Web · Study files · Agent · Think, `ChatTools.kt`); every turn reads its own chat's choices
  (`turnTools`), never the global prefs, which are only the defaults for new chats. The planner sorts
  a message as `TYPE: CHAT | TASK` first; CHAT does no lookups. Settings → My study files adds the
  student's own PDF/Word/text files (`MyFiles.kt`, searched with the pack by `Knowledge`; the agent
  path searches them up front with `Knowledge.searchOwn`). Study passages are numbered with the web
  sources (`STUDY_URL`). **Latest handoff: `docs/HANDOFF-2026-12-01-tools.md`.**
- **`LoadPlan`: one interrupted load is a suspect, two are a failure.** An `adb install` during the GPU
  load used to put the phone on the CPU for the whole version.
- **A 574×280 test page proves nothing about vision.** The engine upscales it to 1104×528; use the
  2208×2800 `evals/pages/bn_exam_hires.png` instead.
- **`MAX_OUTPUT` in tokens is not a character budget.** 2048 tokens of Bengali with LaTeX is only ~260
  visible characters, which looked like a short answer but was a truncation. The ceiling is half the
  model's window now.
- **The step budget and the window are one budget.** On E2B (4096 tokens) a four-part photo request
  spent its 6 steps on checklist updates and lookups, was told a bare "answer my question" and replied
  "your question is not clear"; with more steps it then outgrew the window and the engine died
  mid-answer. Now: checklist/memory calls are free (`JonakiTool.bookkeeping`, capped), the loop stops
  tools when under a third of the window is left, the answer-now note restates the request + open
  checklist items + a word budget, and an engine failure after visible text keeps that text.
- **Web fallbacks (`WebChain`, `Jina.kt`).** Jina is used ONLY when the main path fails (owner's rule):
  search = DuckDuckGo, then Jina search if DuckDuckGo errors or finds nothing (needs the user's key from
  Settings → "Jina AI key"); page reading = direct, then `r.jina.ai` (no key) if the site refuses, errors or
  is empty. An agent `jina_search` tool + "did you answer everything?" self-check was tried and removed: it
  found one extra fact but cost a model round on every web turn. A page is "read" only with ≥150 chars
  beyond its title (`Tools.substantial`): Quora answers apps with HTTP 200 and an error shell. Plain Google
  scraping is not used (blocked for apps; against its terms).
- **Ask the model to fix only what needs judgement.** Told to "remove the [1]", it replaced a correct
  answer with an apology. Mechanical repairs are `Hook.tidy` (app-side, no model round).
- **Android's regex engine is stricter than the JVM's.** `\{.*?}` + `DOT_MATCHES_ALL` compiled in unit
  tests and threw `PatternSyntaxException` on device at class-init, failing every turn with a bare class
  name. Use `[\s\S]*?`. Unit tests cannot catch this — check the class on the phone.

---

## Hard-won constraints — do not regress these

1. **Never launch `ACTION_IMAGE_CAPTURE` for photos.** On Xiaomi/Redmi, MIUI's
   `camopt_killer` SIGKILLs this process when the system camera opens, even while it holds a
   foreground service. Measured exit: `reason=2 SIGNALED status=9`, importance 125. The model
   was lost and the photo import failed after relaunch. Photos stay in-process via
   `CameraCapture.kt` (CameraX). This was the 1.0.1 fix.
2. **Keep model loading in `MainActivity.onResume`.** It is a post-process-death safety net;
   `loadModel()` is idempotent. Loading only from the chat screen left the app stuck on
   “Waking up” if the process was killed while another app was in front.
3. **A model's memory figure is advice, never a permission.** `ChatModel.minTotalRamBytes` is only
   the *warning* threshold. It used to be a hard gate — E4B was withheld below 11 GB total RAM because
   an 8 GB Redmi was made unusable by it — and a second phone disproved that: a **moto edge 50 fusion
   reports the same 7.56 GB** (Snapdragon 7s Gen 3, Adreno 710, 3.1 GB free, **5.7 GB swap**) and runs
   E4B steadily, `GPU + image + audio`, in ~30 s. Total RAM cannot separate those two phones, so it
   cannot be the verdict. What actually holds:
   - **Storage** is the only hard requirement (`Fit.NO_STORAGE`).
   - Every installed model is loadable; the phone decides at load time. A failure surfaces as
     `chat.loadError` with a sentence, never as a crash or a silent kernel kill.
   - `roomyEnough()` drives warnings only (download screen, Settings). It must never filter a model
     out of `installable()` or refuse a load.
   - `tightPhone` in `GemmaEngine` (audio in/out) keys on **the phone**, not on the model: keying it
     on the model's recommendation silently dropped audio for E4B on a 7.5 GB phone.
4. **One conversation at a time.** `GemmaEngine.oneShot()` closes the open chat; callers must
   rebuild it afterwards (`startChat(history(lines))`).
5. **Compact before the window overflows.** `compactIfNeeded()` keeps recent turns verbatim and
   summarises older ones; `maxTokens` is `model.maxTokens`, halved below that model's
   `recommendedRamBytes` (8192 → 4096 for E2B, 4096 → 2048 for E4B).
6. **Keep the model file out of git.** It is downloaded and verified on device; `.gitignore`
   already excludes `*.litertlm` and caches.
7. **Release signing is external.** Do not generate or commit a key to “make it build”; an
   unsigned release APK is expected in a fresh checkout. The original key is on the office PC;
   the exact shipping steps (install over 1.0.0 without losing the model or chats) are in
   `RELEASE.md`.

---

## Current state (2026-11-28)

- Version **1.0.20** / `versionCode 22` (1.0.20: exam mode — real NTRCA/BCS papers and mocks with a
  wall-clock timer, auto-grading, result breakdown and review with explanations).
- Exam mode verified on a Redmi Note 15 Pro+ against a real debug build: 81 papers / 9,030 questions
  listed from `exam.pack`; a 50-question mock resumed after `am force-stop` kept its answers and its
  clock (01:52:09 left on return); submit graded 1 correct / 0 wrong / 49 skipped to a net of 1.0
  with 0.5 per wrong; review marked the key green with ✓ and showed the paper's explanation, and a
  question with none showed "Why this answer?"; the palette sheet jumped to any question.
- In-app camera + model-wake fixes are committed on `main`.
- Debug build verified on a Redmi Note 15 Pro+: PID unchanged across capture, no process-exit
  record, photo landed as a draft chip, model stayed loaded.
- Known gaps from the plan: native LiteRT-LM tool calls (text protocol only), document/share
  paths not exercised on a phone, full agent loop not tested, Python/Chaquopy deliberately
  skipped for code execution (sandboxed JavaScript is used instead).
- Exam mode gaps: the model-written explanation was not exercised on the phone (the dev build had
  no model installed), and a mock is stored with its questions in the attempt file, so a mock is
  reopened from the app's own copy rather than from the pack.

---

## Product context worth knowing

- The desktop app is the reference implementation: `agent.py` has the tool loop and context
  compaction; `chat.html` has the Tutor/figures/demos UI; `figures.py` finds Wikipedia/Commons
  pictures and asks Gemma to verify them. This app ports those ideas; keep behaviour aligned.
- The phone is the product: 8 GB RAM is the recommended line, 4 GB works but slowly, Android 12+.
- The model download is 2.59 GB with resume and SHA-256; do not add another large asset to git.
- Bengali is first-class: `Prefs.answerBengali`, Bengali TTS, Bengali transcript hints.
