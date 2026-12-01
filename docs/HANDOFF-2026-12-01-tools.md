# Handoff — Jonaki AI: tool choices and the student's own files (2026-12-01, evening)

**Next session's focus:** test release 1.0.31 on the phone with real study files (a big PDF), then
pick up the open items below. The earlier handoff of the same day (`HANDOFF-2026-12-01.md`) is about the
photo pipeline; its photo items are still open and its setup notes still apply.

## Where things stand
- Repo: this repository, branch `main`, pushed. Release commit: "Release 1.0.31 (versionCode 33)".
- Release APK: `dist\Jonaki-1.0.31.apk` (dist is gitignored: it exists only on the PC that built it;
  rebuild with `assembleRelease` elsewhere). Same signing key as every release.
- Phone: the owner's Xiaomi Redmi (adb serial `6a5b871`). Release 1.0.31 is installed on it.
  Its settings: **New agent (preview) ON** and **Think ON**, so the owner's chats take the agent
  (harness) path, not the old pipeline. Remember this when reading a trace.
- On the phone, Settings → My study files holds two files the owner/session added: `class-notes.txt`
  (a test note: science fair on 14 February 2027) and the owner's résumé PDF. They are the owner's;
  do not delete them and do not quote the résumé's contact details anywhere.
- Unit tests: `.\gradlew.bat :app:testDebugUnitTest`, all pass.

## What shipped in 1.0.31 (owner's words → what was built)
1. **"In a simple 'Hi' it's searching the web, study files…"**
   - Cause: every typed message searched the study pack first ("hi" matched `HI` in a chemistry
     passage), and the planner wrote a web query for "hi" ("current date and time").
   - Fix (`ChatController.planAnswer`): the planner's first line is now `TYPE: CHAT | TASK`. CHAT drops
     the study passages, cancels the early web search, clears sources/chips and offers no tools.
     The model decides what is chat; there is no greeting word list (owner's rule).
   - Phone: "hi" 37 s with 3 web pages → ~11 s with none. Real questions still search.
2. **"Let the user choose web search / study files / agent mode… per chat, multiple"**
   - `ChatTools.kt`: `ChatTools(web, study, agent, think)` per chat, stored in SharedPreferences
     `chat_tools` keyed by chat id (chat JSON format unchanged). A chat never changed follows the
     Settings defaults live. Removed with the chat.
   - UI: **chips above the message box** (`Composer.ToolChips`): Web · Study files · Agent · Think.
     Filled = on, outline = off. Settings → Answers holds the defaults for new chats and now has a
     "Study files" switch (`Prefs.studyFiles`).
   - Every turn reads `turnTools` (the chat being answered), never the global prefs: old pipeline,
     photo answer keys, harness tool list (`study_search` / `web_search` / `web_fetch` are not even
     offered when off) and the harness prompt.
3. **"Let the user upload their own files to the study files"**
   - Settings → **My study files** → Add your own files (PDF, Word, PowerPoint, Excel, CSV, text).
   - `MyFiles.kt`: reads the file to text, cuts it into ~700-character passages at paragraph and
     sentence ends, saves `files/my_study/<id>.json`. Source name `my files`.
   - `Knowledge.kt`: the pack and the student's passages are searched together (`withOwn` indexes
     them with the pack's tokenizer); `packStamp` includes the own files, so the meaning index
     re-embeds only the new passages (8 passages took ~6 s). `Knowledge.searchOwn` searches only the
     student's files.
   - It does **not** train the model. It is retrieval, like the pack.
   - Limits: 200 MB per file, 1,000 PDF pages, 3 M characters (a 500-page book is ~1.5 M). Past a limit
     the file is cut and the note says so. Big PDFs are read page by page with temp-file memory
     (`Attachments.pdfPages`) and a page counter in Settings. The import runs in
     `ChatController.addStudyFiles` (app scope), so leaving Settings does not cancel it.
   - Scanned PDFs (no text layer) are refused with a clear message. They are NOT OCR'd yet.
4. **Wrong source number ("[1]" pointed at a web page for a fact from the student's file)**
   - Study passages are now numbered in the same list as web pages (old pipeline: study first, then
     web; harness: `study_search` numbers its passages in the turn's `SourceBook`). Their source
     address is `study:<source>/<hash>` (`ChatController.STUDY_URL`): the chip shows a book icon and
     the file name and does nothing when tapped.
5. **Bug found on the way: the meaning index never refreshed.** `Semantic.load/index` returned
   "ready" forever once built, so a pack or file change was not embedded until the app was killed.
   `Semantic.stillCurrent` now drops a stale index and re-indexes (BM25 covers the gap).
6. **Agent path ignored the student's files.** E2B on the harness answered "I do not have
   information" about the résumé without calling `study_search`, even with the file names in the
   prompt. Now `runHarnessTurn` searches the student's own files itself (`Knowledge.searchOwn`, same
   two-shared-words rule) and puts the numbered passages in the user message. Only the student's own
   files, so a greeting brings nothing in.
   Phone result after the fix: "How many years of experience does Monarul have" → "Monarul has over 5 years of experience as a Software Engineer [1]", with [1] = the résumé chip (book icon). Before the fix: "I do not have information".

## Open items (suggested order)
1. **Big-PDF test on the phone.** Only a 2-page résumé and a 3-line note were tried. Add a 200–500
   page textbook PDF: check the page counter, the time to read, the meaning-index time
   ("Indexing your study files… x / y" in Settings), and answer quality.
2. **Scanned PDFs.** Refused today. `Ocr` (Tesseract, Bengali + English) could read rendered pages,
   but it is slow (~5 s a page): it would need a background worker and a progress bar.
3. **Harness and the big study pack.** The harness still relies on the model to call `study_search`
   for the built-in pack. Only the student's own files are searched up front.
4. Photo items from `HANDOFF-2026-12-01.md` are untouched.

## How to test on the phone (same as before)
- Test build over the real app (keeps the model and chats): `.\gradlew.bat :app:assembleDebug -PoverRelease`,
  then `adb push app\build\outputs\apk\debug\app-debug.apk /data/local/tmp/jonaki-dev.apk` and
  `adb shell pm install -r /data/local/tmp/jonaki-dev.apk`.
- Trace: `adb logcat -s AgentStep ChatController Knowledge Semantic`. Look for `PLAN chat=…`,
  `RETRIEVE`, `MODE`, `OPEN tools=[…]`, `index loaded` / `re-indexing`.
- Typing with `adb shell input text` drops words on this phone's keyboard and, when the message box
  is not focused, opens the side menu. Tap the box, check `focused="true"` in a `uiautomator dump`,
  then type one word at a time with `input keyevent 62` between words.

## Gotchas from this session
- **Line endings are mixed across files** (`ChatController.kt`, `HomeScreen.kt` and others are CRLF;
  `Knowledge.kt`, `ExamController.kt`, `harness/Context.kt` are LF). Before committing, check
  `git diff --stat`: a file showing thousands of changed lines had its endings flipped. Restore the
  original style for that file; do not commit the flip.
- Python edit scripts passed through a Git Bash heredoc lose backslashes (`\n` in Kotlin strings).
  Write the script to a file with the Write tool and run it from there.
- The Kotlin daemon sometimes prints `Daemon compilation failed: null`; Gradle then falls back and the
  build still succeeds. Check the APK's time stamp. A stale incremental cache once gave false
  "Unresolved reference" errors: `rm -rf app/build/intermediates/built_in_kotlinc app/build/kotlin`.

## Owner's standing rules
Same as in `HANDOFF-2026-12-01.md` and `AGENTS.md`: level-6 language and PM-style summaries; no
subject-specific word lists or regex in app code; no agent attribution in commits (hook enforces);
never re-download the model; never uninstall the app or clear its data; never print or commit the
release key; keep the owner's email, photos and files private.
