# Handoff: Jonaki AI agent harness — finish, bench, ship

For: the next agent (CommandCode), continuing with full context. Written 2026-11-29.

## Where everything is

- Repo: `github.com/Monarul007/jonaki-ai` (Android, Kotlin + Compose, Gemma 4 E2B on-device via LiteRT-LM 0.19.1).
- **Work branch: `feature/agent-harness`** (pushed; tip `c9abd02`) = `main` + the harness + 7 bug fixes. Not merged to `main`.
  - `7ed7fca` — the harness and fixes (read its commit message: it is the change log).
  - `c9abd02` — merge of `main` (premium UI) into it; builds, 254 unit tests pass.
- `main` (`d671eab` before this handoff doc): exam explanations + presets, exam "desk" redesign, release 1.0.22, premium UI on all screens.
- **Start by reading** `AGENTS.md` → section **"Agent harness"** (architecture table, bench and trace commands). Then `app/src/main/java/com/offlinegemma/app/harness/*.kt` (≈900 lines, well commented) and `ChatController.runHarnessTurn`.
- Local checkouts on the original PC (git worktrees of one repo): `D:\practice\litert-lm\mobile-exam` (`feature/agent-harness`), `mobile-ui` (`premium-ui`, merged), `mobile` (`test/lfm-small-model`, LFM2.5 experiment — never ship). `D:\practice\litert-lm` itself is not a git repo.

## Goal (user's words, condensed)

"Investigate every step of the Jonaki agent flow, find problems, build a proper harness — how ChatGPT/Claude work under the hood but for Jonaki's purpose — matching Claude Code's agent workflow." User decisions: **AI decides, app guards with hooks**; **native tool calls, text format as fallback**; **build beside the old path behind a setting, switch only when the bench says it is at least as good**; include core loop + tools + hooks, task list, sub-agents, memory and Claude Code's other essentials. Also asked for **better memory (RAM/context) optimisation**.

## Done

- Investigation of the old flow (problems list is in the approved plan; the 7 urgent ones are fixed — see `7ed7fca`).
- Phase 0 spike (`harness/HarnessSpike.kt`, run with `--ez harness_spike true`, logs tag `HarnessSpike`): native calls correct for calculate / study_search (Bengali) / web_search, none for a poem; `Conversation.clone()` isolated; `ResponseFormat.json` works with `enableResponseFormat = true`.
- Harness core, tools, hooks, prompt builder, context manager, memory (+ Settings UI), bench switch (`JONAKI_HARNESS=1`), `HarnessLoopTest` (scripted model) and `FixNowTest`.
- Device: harness **passed** `gp_math_percent` (called `calculate`, answered 399.5, 191 s on the emulator). The fixed old path passed `gp_sky_blue` (100 s). Nothing else benched yet.

## Remaining (in order)

> **Updated 2026-11-29.** The harness is merged into `main` and pushed, along with the work below.
> Items 3 and 4 and most of 5 are done; **item 1 (the 68-case bench) is still the gate** for item 6.

1. **Bench old vs new on all 68 cases** (`evals/cases.json` + `exam_cases.json`): `JONAKI_HARNESS=0` then `=1`, from `mobile-exam`: `python -I evals/run_evals.py`. Read every answer in `evals/results/<ts>/report.md` by hand (word-list scores are rough; e.g. `ntrca_prithibi_synonym` was marked PASS with a wrong answer). Old-path emulator baseline before the fixes: 34/68, `evals/results/20261129-1353` (local only, gitignored). Switch rule: harness pass rate ≥ old and median time ≤ old +20%. Expect ~1.5–3 min per question on the emulator (CPU only) — run in the background, one case set at a time.
2. **Fix what the bench shows** in the harness (prompt guidance in `PromptBuilder`, tool descriptions in `CoreTools`, hooks). Keep the AI deciding; do not add routing regex.
3. ~~**Phase 4 — sub-agents**~~ **Done** (`harness/SubAgent.kt`): serial, own role, no tools, restores the chat in a `finally`. The planner and the arithmetic verdict run through it; `ChatController.subAgent(name, role, prompt, restore)` is the entry point.
4. ~~**Phase 5 — checklist UI**~~ **Done** (`AnswerView.Checklist`): reads the `todo_write` row, ticks live mid-turn, styled with `ui/Desk.kt`. The chip name moved from `plan` to `todo_write` so it cannot collide with the old pipeline's decision chip.
5. ~~**Harness gaps**~~ **Partly done**: text-protocol fallback (`TextProtocol.kt`) and summary-based compaction (`ContextManager.split` + `Digest`) are in, and `HarnessSpike.kt` is deleted. **Still open:** code-test turns still use the old path (`prefs.harness && !testCode`); thinking mode not wired; `ResponseFormat.json` not used for verdicts.
6. **Switch default** (`Settings.harness` default true), remove the old pipeline from `ChatController.runAnswer`, `Rules.kt` heuristics, dead code (unreachable verifier block, `NOT_CITED`, `pureSum`, `Tutor.NO_BACKSOLVE`, `Adjudicator.contradicts`).
7. **Merge and push** — `main` is already the branch of record; keep it that way.
8. Other problems found but not fixed (old path, lower priority): OCR fallback text lacks `[Line N]` tags (`Ocr.kt` ~96/129); ASR + Gemma fallback run on the main thread (`ChatController.transcribeFirst`); figure fallback `oneShot` runs even offline; `keepBengali` strips legitimate CJK/Arabic; `TEACH_RX` is English-only; documents capped at 5,000 chars in the old path; `JsRunner.runnable` misses `while(1)`.
9. **New (2026-11-29):** `earlySearch` (commit `f249bcb`) fires for any message ≥12 chars *before* the planner decides, so a maths question still does a wasted web search and `gp_math_percent` fails "searched when it should not" on the old path. Confirmed pre-existing, not introduced by the harness work.

## Done since this handoff (2026-11-29)

- `9ea7431` — photo goes to the model's own eyes; Tesseract runs only when the phone has no image
  backend or when the model asks via `read_page` (on demand, cached for the turn). Fixed the answer
  truncation: `MAX_OUTPUT` was 2048 tokens ≈ 260 Bengali characters. Added a real 2208×2800 Bengali
  page and four cases to the bench, plus `JONAKI_OCR=0`.
- `6d8ce1e` — `SubAgent` + `SubAgentTest`.
- `159c78c` — checklist UI, `todo_write` parser fix (JSON array vs lines), `HarnessSpike` deleted.
- `ecd5cd0` — text-protocol fallback, summary-based compaction.


## Environment and gotchas

- Android SDK `D:\Android-SDK`; emulator AVD `Gemma_Phone` (x86_64, 6 GB): `D:\Android-SDK\emulator\emulator.exe -avd Gemma_Phone -no-snapshot-save -no-audio -no-boot-anim`. **The emulator process exited at the end of this session — start it again.** Debug package `com.offlinegemma.app.dev` already holds both models (`gemma-4-E2B-it.litertlm`, `lfm2.5-2.6b.litertlm`) in its files: **never uninstall it or clear its data** (user rule: reuse models, never re-download). Install with `adb install -r`. The chosen model must be Gemma (`--es use_model E2B` then force-stop + restart; `use_model` alone does not reload a running model).
- Gitignored files a fresh checkout needs: `local.properties` (`sdk.dir=D\:\\Android-SDK`), `third_party/sherpa-onnx-2.0.3.aar` (SHA-256 pinned in `app/build.gradle.kts`; from k2-fsa GitHub release v2.0.3), `app/src/main/assets/knowledge.pack`. `exam.pack` and `D:\ShikkhaSathi\data` are NOT on this PC (office PC), so exam mode uses the knowledge.pack fallback (no subject labels).
- Release signing key lives outside the repo (`%USERPROFILE%\.android-keys\`); never print, copy or commit it. Signed release: `.\gradlew.bat :app:assembleRelease` (1.0.22 built at `mobile-exam\dist\Jonaki-1.0.22.apk`, without exam.pack).
- Windows shell traps: in git-bash set `MSYS_NO_PATHCONV=1` for adb paths; PowerShell 5 `Set-Content`/`Get-Content -Raw` re-encodes Bengali to mojibake — edit Kotlin with a proper editor/Python `encoding='utf-8'`; inline Python heredocs with `\\n` escapes failed to match repeatedly — prefer exact-string edits.
- Commit messages: **no co-author / "generated with" / agent attribution lines** (AGENTS.md hard rule; hook in `tools/install-hooks.sh`).
- Product rules (user): no subject-specific rules, word lists or regex in app code — the model owns meaning (hooks check structure only); judge by answer correctness for real students; explain to the user in very simple words (10-year-old level), PM-style summaries (outcomes, not filenames).

## Suggested skills

- `tdd` — new harness pieces (SubAgent, text fallback, checklist) test-first with the scripted model in `HarnessLoopTest`.
- `diagnose` — for bench failures (reproduce one case with `--only`-style single ids, read `adb logcat -s AgentStep`).
- `run` — launch the app on the emulator to see a change working.
- `code-review` — before merging `feature/agent-harness` into `main`.
- `design-skills:design-elevation` — if touching UI (checklist), keep the `ui/Desk.kt` look.
