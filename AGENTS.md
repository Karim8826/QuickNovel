# QuickNovel — Project Bible, Handover & AI Agent Instructions

> **This is the single source of truth for this project.** Read it before doing any work. It records project history, protected working systems, current implementation status, unresolved investigations, test requirements, and the user's working rules. Keep it current continuously.

Repository: https://github.com/Karim8826/QuickNovel  
Primary working branch: `feature/ai-translation-modes`  
User fork: Karim8826/QuickNovel

## 0. Mandatory startup instruction — do this first

At the start of **every** new conversation, agent session, handoff, or task:

1. Open and read this exact file from the repository's current target branch: `AGENTS.md`.
2. Verify the repository, target branch, latest HEAD SHA, and latest relevant commits. Do not assume the branch or commit is unchanged from a previous chat.
3. Read the latest Change log entry and current status sections below.
4. Inspect the actual source code and workflows relevant to the request. This document is a handover, not a substitute for checking current code.
5. If the file cannot be accessed, stop and tell the user. Do not pretend to have read it or proceed based on an old summary.

**Priority:** The user may refer to this document as **“the bible”**, **“project bible”**, **“handover file”**, or **“AGENTS.md”**. All mean this file. Its project boundaries and rules are mandatory unless the user explicitly changes them.

## 1. Non-negotiable working rules

1. **Fix defects, do not merely report them.** If you discover a bug, regression, omission, unsafe assumption, or meaningful UX problem in code you wrote or are responsible for, investigate it and fix it in the same work session. Do not stop at an audit report.
2. **Understand the existing app before editing.** Trace relevant data flow, storage model, navigation, download lifecycle, reader behavior, and existing conventions. Reuse established app functionality instead of creating parallel implementations without a clear reason.
3. **Protect working features.** Do not modify unrelated systems. In particular, do not touch WTR-Lab login/embedded browser/catalogue/AI chapter integration, the native downloader, or working AliceSW provider/catalogue/chapter fetching unless the user explicitly asks or a verified dependency requires it. If a change could affect one of these, inspect and test the impact first.
4. **No regressions to existing translators.** AI translation work must preserve the existing translation framework and provider implementations unless explicitly authorized.
5. **Chinese-to-English is critical.** Preserve chapter order, paragraphs, punctuation, formatting where practical, and complete translation coverage. Never silently accept partially translated chapters.
6. **Keep native Chinese downloads and AI-translated downloads separate.** AliceSW's native downloader saves the original Chinese novel. The added AI exporter/downloader is only for AliceSW novels translated by the app. It must not replace, intercept, or alter native Chinese downloads.
7. **AI EPUBs are first-class downloaded novels.** Save them through QuickNovel's existing downloaded-novels/library mechanisms so they appear in the Downloads page and open in the normal reader. Mark AI-translated downloads with a visible `AI` tag beside the title. Do not label ordinary/native downloads as AI.
8. **AI exports are cumulative and resumable (Option A).** Exporting chapters 1–50 and later 51–100 must update/merge the same AI novel so the resulting EPUB contains chapters 1–100. Re-exporting overlapping ranges should reuse valid saved translations and fill missing chapters. Do not create duplicate novel entries or treat a later range as a separate book.
9. **Preserve source chapter identity.** Partial/non-contiguous exports must retain original AliceSW chapter indexes and full source chapter count. Distinguish source indexes from the number of EPUB sections actually present. Restore this correctly after process death/restart; do not mark chapters downloaded merely because a higher index exists.
10. **Stable identities and safe background work.** Avoid collision-prone identifiers for book/work identity. Background exports must be resumable, cancellation-aware, report accurate progress, and handle duplicate requests explicitly rather than silently ignoring them.
11. **UX matters.** Test small screens, scrolling, keyboard/IME behavior, accessibility labels, loading/empty/error states, cancellation, retry, and returning to active background work. Progress must reflect the actual worker stage. Avoid UI-thread work, unnecessary recomposition, memory spikes, and app lag.
12. **Audit before building.** Review the full diff and relevant call sites; look for compile errors, lifecycle problems, stale state, race conditions, incorrect metadata, resource leaks, performance/lag, and edge cases. Add focused tests for logic that can be unit-tested.
13. **Run verification.** Run relevant unit tests and configured builds/workflows. Check actual job results and artifacts. A successful commit or queued workflow is not a successful build.
14. **Be exact about status.** Never claim code was pushed, tests passed, a build succeeded, or an APK exists unless verified from tool output. Separate implemented, tested, pending, and unverified work. Never invent download links or artifact paths.
15. **Batch related work.** Avoid repeated builds for tiny changes when a coherent batch can be reviewed and tested together. Do not start a build before user-approved implementation is ready unless the user explicitly requests an immediate build.
16. **No unrelated scope creep.** Do only requested work and necessary fixes. Ask one focused question if a decision materially affects architecture or user-visible behavior and cannot safely be inferred.
17. **Update this file continuously.** Every commit that adds, modifies, or deletes application code, tests, build configuration, or project behavior MUST also update this file's Change log in the **same commit**. Record the date, exact changed areas/behavior, tests run and outcomes, workflow/build status, artifact status, and known limitations. Do not leave updates until the end of a project or handover. If no code changes are made, do not fabricate a code-change entry.
18. **Keep the handover current.** When a feature's status changes, a bug is fixed/discovered, a test is added/fails/passes, a workflow is run/cancelled, or the user changes a requirement, update the relevant status/backlog section as well as the Change log. Mark completed items with evidence; move obsolete items to history rather than silently deleting context.
19. **Start every work session here.** Read this file from the current target branch, verify branch/HEAD, then inspect latest commits and relevant code. Do not rely on an old chat summary when repository state can be checked directly.

## 2. Project history and what has been built

### 2.1 QuickNovel and AliceSW source integration
- The project is the user's QuickNovel Android fork.
- Original upstream project: https://github.com/LagradOst/QuickNovel
- User fork: https://github.com/Karim8826/QuickNovel
- AliceSW website: https://www.alicesw.com/
- AliceSW is a Chinese-language novel source. Its book pages use routes such as `/books/{id}`; chapter reading pages use `/read/{id}`.
- AliceSW provider integration was developed in the `feature/alicesw-provider` work and then carried forward into current work.
- The user reported the AliceSW provider was working correctly after previous fixes. Treat its catalogue, search, login, chapter fetching, translations of metadata, and navigation as protected working functionality. Do not rewrite it casually.
- Previously identified performance/UX concerns included slow catalogue/category loading (including a long wait on Most Popular) and Open-to-website behavior. Do not assume these remain broken; verify only if the user asks or a related change risks them.

### 2.2 AI translation framework and configuration
User's goal is to add AI translation as an additional option within the existing translation architecture, not replace existing translators.
- Existing translation providers/framework must remain intact.
- User wants multiple AI model choices (initially Gemini and Cohere, with a broader set of around 4–5 model choices discussed), and the UI wording should say **AI translation model**, not confuse it with novel-source providers.
- User wants users to add and remove multiple API keys, especially keys from multiple Google accounts, see which keys are active/exhausted/limited, and select/switch among their own keys.
- User does not want automatic switching between different models at this stage. Switching among configured keys for the same selected model is the acceptable fallback direction.
- The user requires no payment or credit card as a prerequisite for the intended free-tier workflow. Provider free-tier policies and quotas can change; never promise unlimited availability.
- Keys must be stored locally and handled securely; do not expose them in logs, crash reports, UI screenshots, or commits.
- Keep the settings UI straightforward and include usable in-app setup guidance/tutorials.
- Translation quality is especially important for Chinese-to-English. Entire chapters must be translated; untranslated Chinese fragments, missing batches, broken paragraph order, or partial success must be detected rather than silently accepted.
- The user previously reported one case where chapter 2 translated but chapter 1 repeatedly failed. This requires diagnosis against current code/provider responses before claiming it is fixed.
- Earlier discussions included slow chapter translation and possible parallel translation/multiple keys. Any concurrency change must be evidence-based and bounded by provider quotas, rate limits, memory, ordering, cancellation, and app responsiveness. Do not simply maximize parallelism.
- Retry must not get stuck repeating the same failed state without meaningful recovery. Inspect error classification, retry/backoff, request payloads, and checkpoint state before changing it.

### 2.3 WTR-Lab
- WTR-Lab login, embedded browser/session, catalogue, and AI/web chapter support are established working systems from the user's perspective.
- User previously requested WTR-Lab sign-in in Settings and an embedded browser that uses the web session/cookies, with a visible logged-in state.
- The magic-link flow was problematic: email sends a magic link; opening it in a browser leads to a short countdown before sign-in. Several links failed in the attempted native sign-in flow.
- User chose to shelve/fix the magic-link flow later after the embedded browser direction was explored.
- **Current instruction: do not touch WTR-Lab at all unless the user explicitly asks.** Do not reopen the login flow, refactor its session handling, or modify its catalogue/AI chapter integration as part of unrelated work.

### 2.4 AI-translated EPUB export/download — current active work
User clarified the separation explicitly:
- The existing native downloader downloads the original Chinese AliceSW novel.
- The new exporter/downloader is only for novels translated by the app (AI-translated AliceSW novels).
- Those translated novels must be saved in QuickNovel's existing Downloads page and be readable like other downloaded novels.
- Each AI-translated novel must show an extra visible **AI** tag next to its title.
- User approved **Option A**: exports of separate chapter ranges accumulate into one EPUB/book. Example: export 1–50, then 51–100; user sees one AI novel with chapters 1–100. Overlapping ranges should not create duplicates or erase valid saved translations.

Latest implementation batch included:
- AI EPUB manager changes to separate full source chapter count from the number of saved EPUB sections.
- Restoration of original zero-based chapter indexes from checkpoint names such as `ai_translated_<index>.txt`, including non-contiguous saved indexes.
- Reader-side AI EPUB validation based on actual EPUB section count rather than the highest source index.
- AI marker in Downloads list and grid for entries using the dedicated AI import source.
- AliceSW-only guard on the reader-side AI EPUB save path.
- Unit test for non-contiguous checkpoint index parsing/restoration.
- SHA-256-derived stable identity in place of collision-prone `String.hashCode()` for AliceSW export work identity and fallback novel identity.

Commits in that implementation batch:
- `4202c214faa742c14177ea9067ec7c3d9e7fcbe4`
- `21995d0d69066320666de3fe5d50a2e3b1cf5dac`
- `21b692876ee8a74689bf8dcec70b8b9e039b65cc`
- `15d69e465517dc0cc01e3609b8451532c7dc932c`

## 3. Protected systems — do not touch without explicit approval

| System | Current user-reported status | Rule |
|---|---|---|
| AliceSW provider: catalogue, search, book metadata, chapter fetching | Working as intended after prior fixes | Freeze; only change if explicitly requested or a proven dependency requires it |
| AliceSW native Chinese downloader | Already works and downloads original Chinese novels | Absolutely keep separate from AI EPUB flow |
| WTR-Lab login, embedded browser/session, catalogue, AI/web chapters | Working features; magic-link issue was shelved | Do not touch |
| Existing non-AI translation providers/framework | Must remain functional | No replacement/refactor without explicit approval |
| Normal QuickNovel Downloads and reader behavior | Existing app functionality | Reuse and preserve; do not regress |

A protected system is not immune from testing. Run regression checks when a change could affect it, but do not modify it just to “clean it up”.

## 4. Current branch and verification snapshot

Snapshot date: **2026-12-21**. This must be refreshed by the next agent before relying on it.

- Branch: `feature/ai-translation-modes`
- Latest branch HEAD at snapshot: `040b770c4382cdf57df7bb1827d1821cdbfc9dcc` (documentation-only commit updating this file).
- Latest application-code commit in the current AI EPUB batch: `15d69e465517dc0cc01e3609b8451532c7dc932c`.
- GitHub Actions workflow run `50781170596` (AliceSW provider build) ended with **cancelled**, not success.
- That run produced **zero artifacts**.
- Therefore, the latest AI EPUB application changes are committed, but the associated build/test workflow is **not verified successful**. Do not tell the user an APK is ready.
- Physical device/emulator verification has not been performed for this batch.
- The existing unit test was added, but its successful execution is not established by the cancelled workflow. Verify it independently in the next work session.
- The current code's actual state may have moved since this snapshot; always inspect current GitHub branch/HEAD and Actions before building or changing anything.

## 5. Outstanding work and verification backlog

These are open validation tasks, not proof that every item is currently defective. Reproduce each issue against current HEAD before changing code. Fix confirmed defects rather than merely documenting them.

### P0 — verify the latest AI EPUB implementation
1. Run the relevant unit tests, including the AI EPUB checkpoint-index test. Record exact command and outcome.
2. Run the correct Android build workflow for the current branch. Diagnose failures; do not treat cancellation as success.
3. Confirm an installable APK artifact exists, download it only if the workflow actually produced it, and verify its exact artifact name/link.
4. Inspect the complete diff and current call sites for all commits listed above. Check metadata, source-index mapping, EPUB section counts, identity generation, and import-source tagging.
5. Test on a real device or emulator if available. If unavailable, state that explicitly rather than claiming UI/runtime verification.

### P0 — end-to-end cumulative AI EPUB behavior
Test using one AliceSW novel and verify:
- Export chapters 1–50 -> one AI entry appears in Downloads with an AI tag and opens in the normal reader.
- Export chapters 51–100 -> the same entry is updated; it contains chapters 1–100 in correct source order.
- Export an overlapping range (for example 40–60) -> valid existing chapters are reused; no duplicate chapters or novel entries appear.
- Export a non-contiguous range -> original source chapter indexes remain correct; no false contiguous-index assumptions.
- Close/restart the app between exports -> saved translations/checkpoints restore correctly.
- Cancel an export, retry it, and submit a duplicate export request -> behavior is safe, visible, and deterministic.
- A failed/incomplete translation is not included as a successful chapter.
- Full source chapter count, actual saved EPUB section count, chapter titles, novel metadata, and AI tag remain consistent.
- Native Chinese download of the same AliceSW novel still works independently and is not overwritten or mislabeled.
- A normal non-AI downloaded novel remains unchanged and has no AI tag.

### P1 — AI translation quality, reliability, and performance
1. Reproduce and diagnose the previously reported chapter-specific failure (chapter 2 succeeded while chapter 1 repeatedly failed). Capture sanitized error categories and request/response behavior; never log API keys or private content unnecessarily.
2. Check for untranslated Chinese fragments in otherwise English chapters, missing translation batches, dropped paragraphs, duplicated output, reordered sections, malformed HTML/markup, and truncation.
3. Verify retry behavior: transient network/provider errors, quota/rate-limit errors, invalid keys, malformed model output, and permanent input errors should not all follow the same retry path.
4. Measure translation time and memory/CPU impact before optimizing. Evaluate bounded parallelism only with provider limits and correct chapter/batch ordering.
5. Verify multiple keys for the same model: add/remove, persistence, active/exhausted/limited state, key selection, quota recovery, and safe fallback. Do not implement cross-model auto-switching unless user approves.
6. Confirm all existing non-AI translators still work after any AI translation change.
7. Test offline/poor network, app backgrounding, process death, cancellation, and resumption.

### P1 — UI and user experience
- Check AI model selection and key-management settings on small screens.
- Verify key status labels are accurate and update after quota/rate-limit responses.
- Verify loading/progress/error/retry states are clear and do not freeze the reader.
- Check Downloads list and grid layouts, AI tag visibility, long titles, dark/light themes, accessibility, and scrolling.
- Ensure no heavy translation or EPUB work blocks the main thread.

### Deferred / do not start without user instruction
- WTR-Lab magic-link sign-in repair or session redesign.
- Changes to WTR-Lab embedded browser, cookies, catalogue, or AI chapter source behavior.
- AliceSW catalogue/search/chapter-fetch performance rewrites or other provider refactors.
- Any replacement of existing translation providers.
- Automatic switching between different AI models.
- New downloader architecture that duplicates QuickNovel's native download system.

## 6. Required workflow for every task

1. Read this file and inspect the current branch/HEAD.
2. Confirm the user's requested scope and identify protected systems that could be affected.
3. Trace the relevant app flow end-to-end before coding.
4. Identify risks and define the smallest safe change set.
5. Implement the requested work and fix defects discovered during investigation.
6. Add/update tests for parsing, range math, metadata, persistence, merging, and state restoration as applicable.
7. Review the full diff, including this file's updated status and Change log.
8. Run tests/build and inspect workflow jobs/artifacts. If something fails, diagnose and fix it; do not hide or work around a real failure.
9. Update the status/backlog and Change log with exact outcomes in the same commit as code changes.
10. Report the commit, changed behavior, tests/build status, artifact status, and remaining limitations. Never call pending checks complete.

## 7. Change log

### 2026-12-21 — Expanded project bible and handover
- Expanded this file from a short coding-rules document into the project's main handover: project history, working feature boundaries, protected systems, user requirements, active AI EPUB work, current verification state, and prioritized test backlog.
- Added mandatory startup instructions so every new agent must locate and read this file before work.
- Made continuous maintenance mandatory: agents must update the relevant status/backlog and add a Change log entry whenever code, tests, configuration, behavior, requirements, or verification status changes. Code changes and their log update must be in the same commit.
- Verified current branch HEAD: `040b770c4382cdf57df7bb1827d1821cdbfc9dcc`.
- Verified Actions run `50781170596` ended **cancelled** and returned zero artifacts. Latest AI EPUB application changes therefore remain unverified by that workflow.
- No application code was changed in this documentation-only update.

### 2026-12-21 — AI EPUB cumulative download and identity work
- Added cumulative AI EPUB handling so later chapter ranges are intended to merge with existing saved chapter checkpoints for the same AliceSW novel.
- Updated download-state restoration to read original zero-based chapter indexes from AI checkpoint filenames rather than assuming saved chapters form a continuous range starting at zero.
- Separated source chapter count from actual EPUB section count in AI EPUB metadata, including the full source chapter count when the user exports only a partial range.
- Updated reader-side AI EPUB cache validation to use the EPUB section count rather than the highest source chapter index.
- Added an AI title marker to the Downloads list and grid for the dedicated AI import source.
- Restricted the reader-side AI EPUB save path to AliceSW novels.
- Added a unit test for restoration of non-contiguous source chapter indexes.
- Replaced URL `String.hashCode()` use for AliceSW export work identity and fallback translation identity with a truncated SHA-256 digest.
- Commits in this work batch: `4202c214faa742c14177ea9067ec7c3d9e7fcbe4`, `21995d0d69066320666de3fe5d50a2e3b1cf5dac`, `21b692876ee8a74689bf8dcec70b8b9e039b65cc`, `15d69e465517dc0cc01e3609b8451532c7dc932c`.
- Verification: GitHub Actions run `50781170596` was subsequently confirmed **cancelled** with zero artifacts. Build/test success, live AliceSW smoke test, and APK artifact are **not confirmed**.
- Runtime verification on a physical Android device/emulator has not been performed in this work batch.
