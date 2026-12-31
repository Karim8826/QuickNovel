# QuickNovel — Project Bible, Handover & AI Agent Instructions

> **Single source of truth for this project.** Every agent must read this file before doing work. It defines the product goals, protected systems, development rules, priorities, verification standards, current status, and handover history. Keep it accurate as the project changes.

- Repository: https://github.com/Karim8826/QuickNovel
- Upstream: https://github.com/LagradOst/QuickNovel
- User fork: https://github.com/Karim8826/QuickNovel
- Primary working branch: `feature/ai-translation-modes`
- Project file: `AGENTS.md` at repository root

---

## 0. Mandatory startup procedure

At the beginning of every new conversation, agent session, handoff, or task:

1. Read this exact `AGENTS.md` from the current target branch.
2. Verify the repository, branch, latest HEAD SHA, and recent commits. Never assume a previous session's branch or commit is still current.
3. Read the current project priorities, protected-system rules, status, backlog, and latest Change log entries.
4. Inspect the actual source code, tests, build configuration, and workflows relevant to the task. This document is a handover, not a substitute for source inspection.
5. Check whether there are uncommitted or concurrent changes before editing. Do not overwrite another contributor's work.
6. If this file or the relevant repository state cannot be accessed, stop and tell the user. Do not pretend to have inspected it.

The user may call this document the **bible**, **project bible**, **handover**, or **AGENTS.md**. These refer to this file. The user's latest explicit instructions override older historical notes; update this file when requirements change.

## 1. Product mission and approved priorities

The goal is a **working, smooth, stable, reliable QuickNovel Android app** that can read novels from AliceSW and WTR-Lab, translate AliceSW novels reliably with AI, and save those translations for later reading.

The app must remain responsive and predictable. More features are not progress if they break existing functionality, introduce lag, lose data, or make reading unreliable.

### Approved development order

1. **AI translation reliability and quality.**
2. **AI EPUB exporter/downloader reliability and end-to-end behavior.**
3. **General application stability, performance, UX, and regression audit.**
4. **WTR-Lab search repair**, as a separate, isolated task when reached. It is the only permitted WTR-Lab code-change scope.

Do not silently reorder these priorities. If a serious release-blocking defect is discovered elsewhere, report its impact and ask before changing the approved order unless the user has already authorized the necessary emergency fix.

### Overall quality requirements

- No avoidable crashes, hangs, freezes, data loss, or broken navigation.
- No unnecessary UI lag, main-thread blocking, memory spikes, or excessive background work.
- Preserve existing QuickNovel features and established app architecture.
- Use existing download, library, reader, persistence, and translation mechanisms where appropriate instead of creating parallel systems.
- Make loading, progress, empty, error, retry, cancellation, and completion states accurate and understandable.
- Handle app restarts, process death, network interruptions, and provider errors safely.
- Keep changes appropriately scoped and avoid unrelated refactoring.

## 2. Non-negotiable development rules

These are mandatory for every agent and every task.

1. **Inspect before changing.** Trace the relevant code path and its callers, data flow, persistence, lifecycle, UI, and dependencies before editing.
2. **Look for mistakes and oversights proactively.** Do not only implement the literal request. Review the surrounding implementation for edge cases, incorrect assumptions, missing state handling, race conditions, data inconsistencies, regressions, and UX problems that are directly related to the task.
3. **Fix confirmed problems, not just report them.** When review or testing reveals a defect within the approved scope, investigate its root cause, implement the appropriate fix, and add a regression test where practical. Do not knowingly leave an in-scope defect in place and merely mention it in the final summary.
4. **Respect scope and protected systems.** Fixes must remain within the approved task. If a discovered problem requires changing a protected system or expanding scope, stop and obtain the user's approval.
5. **Preserve working behavior.** Do not rewrite functioning systems for style, convenience, or speculative cleanup. Prefer the smallest safe change.
6. **No translation regressions.** AI translation work must not break or replace existing non-AI translators or the shared translation framework.
7. **No downloader confusion.** Keep original Chinese downloads and AI-translated downloads separate.
8. **Test behavior, not just compilation.** Use focused tests, integration checks, workflow builds, and runtime/device checks where available.
9. **Review the whole diff.** Inspect every changed file and relevant call site for accidental edits, unused code, duplicated logic, unsafe assumptions, compatibility issues, and hidden regressions.
10. **Check performance and UX.** Consider small screens, scrolling, keyboard/IME behavior, accessibility, themes, long titles, progress accuracy, retries, cancellation, and returning to active work.
11. **Be exact about verification.** Clearly distinguish implemented, unit-tested, build-verified, runtime-tested, device-tested, and user-confirmed. Never claim a test or build passed without evidence.
12. **Do not fabricate artifacts or links.** Only provide an APK/download link when the exact artifact exists and its download link has been verified.
13. **Batch related work.** Complete related implementation and review before starting a build. Avoid unnecessary repeated builds for tiny changes.
14. **No unauthorized scope creep.** Do not add features, change architecture, or modify protected integrations without approval.
15. **Keep the user informed with a useful final report.** After implementation, summarize what changed, what defects/oversights were found, what was fixed, tests and build results, remaining risks, and the exact GitHub Actions build/status link for the relevant commit.
16. **Update this bible continuously.** Every commit that changes application code, tests, build configuration, or project behavior must also update this file's relevant status/backlog and Change log in the same commit.
17. **Record honest history.** Do not erase failed tests, cancelled workflows, or unresolved defects from the record. Mark them accurately and move superseded information into history when necessary.

## 3. Protected systems and strict boundaries

### 3.1 WTR-Lab — completely frozen except search

<badge>Protected integration — strict freeze</badge>

The user's latest report is that WTR-Lab works properly except for its search function.

Working features to protect include:
- Login and account/session behavior.
- Embedded browser and website session/cookies.
- Logged-in state and access to sign-in-required content.
- Novel catalogue and browsing.
- Opening novels and loading/reading chapters.
- Existing WTR-Lab web/AI chapter functionality.
- Related UI, navigation, and persistence.

**Absolute rule: do not modify any WTR-Lab functionality except the search function.**

Prohibited unless the user explicitly changes this rule:
- Refactoring WTR-Lab code.
- Optimizing or redesigning WTR-Lab.
- Changing login, magic-link, embedded browser, cookies, authentication, or session handling.
- Changing catalogue, novel details, chapter fetching, reading, or web/AI chapter behavior.
- Changing WTR-Lab interfaces or shared abstractions in a way that alters its behavior.
- Opportunistic cleanup of WTR-Lab files.

The one approved exception is the isolated WTR-Lab search repair:
1. Reproduce the search problem on current code.
2. Identify the actual cause.
3. Make the smallest search-specific change possible.
4. Add focused tests where practical.
5. Verify search behavior.
6. Regression-test the protected WTR-Lab login/session, catalogue, novel opening, and chapter reading paths.
7. If the search fix requires modifying anything beyond search-specific code or a strictly necessary shared dependency, stop and ask the user first.

For unrelated work, do not edit WTR-Lab. If a proposed change might affect WTR-Lab indirectly through shared code, inspect the dependency and run regression checks. If safety cannot be established without modifying WTR-Lab, stop and ask.

Historical note: a previous magic-link flow investigation was shelved. It is not authorization to reopen or change that flow.

### 3.2 AliceSW provider — preserve working source integration

AliceSW is a Chinese-language novel source. The user reports that the current provider works:
- Latest novels load.
- Catalogue browsing/sorting works.
- Covers and pictures display.
- Titles and metadata display.
- Novel pages open.
- Chapter lists load.
- Chapters open and can be read.

The current readability problem is that AliceSW content is Chinese and native translation does not translate it adequately. AI translation is the intended solution.

Rules:
- Preserve the functioning AliceSW source/provider integration.
- Do not casually rewrite catalogue, sorting, cover, metadata, chapter-list, chapter-fetching, or navigation code.
- Keep source fetching separate from AI translation responsibilities.
- Do not make AI translation a replacement for the AliceSW provider.
- Test AliceSW browsing and reading if a change touches shared code or can affect these paths.

Earlier performance and Open-to-website concerns were reported historically. Do not assume they remain active defects; reproduce them against current code before making changes.

### 3.3 Native QuickNovel downloader — preserve it

The existing native downloader saves the original Chinese AliceSW novel.

- Keep its current purpose and behavior.
- Do not replace or intercept it with the AI exporter.
- Do not change normal downloads into AI downloads.
- Test native downloading if a shared download/library/reader component is changed.

### 3.4 Existing non-AI translation systems — preserve them

AI translation is an additional option within the existing translation framework.

- Do not remove, replace, or casually refactor existing translation providers.
- Changes to shared translation code require careful call-site review and regression tests.
- Existing non-AI translators must continue to work after AI translation changes.

## 4. AliceSW AI translation — priority 1

### 4.1 Current model strategy

There are currently **four implemented AI translation models**.

Approved direction:
- Keep the four existing models for now.
- Keep the design extensible so additional models can be added later.
- Adding a model must not require replacing or destabilizing existing models.
- Preserve model selection and the existing settings experience unless a necessary defect is identified.
- Do not add automatic switching across different models unless the user explicitly approves it.
- Support multiple user-provided API keys for a selected model where the current provider integration permits it.

### 4.2 Main translation objective

The primary use case is **Chinese-to-English novel translation**. It must be reliable, complete, coherent, and readable.

A chapter displaying English text is not sufficient proof of success. Verify that the entire source chapter has been translated.

Requirements:
1. Every chapter must be handled, including chapter 1.
2. No unintended Chinese paragraphs or fragments may remain in an English translation.
3. No source paragraphs may be silently omitted.
4. No paragraphs may be duplicated.
5. Paragraph and chapter order must be preserved.
6. Long chapters must be split into safe batches without truncation or loss.
7. Failed or missing batches must be detected and retried appropriately.
8. A chapter must not be marked successful if any required batch failed or output is incomplete.
9. Previously successful translations should be reused where valid.
10. Translation progress, completion, and error states must reflect actual work.
11. Translation must not freeze the reader or block the main thread.
12. Improve speed only without sacrificing completeness, quality, ordering, or provider-limit safety.
13. Handle network interruptions, app backgrounding, cancellation, process death, and resumption safely.
14. Preserve titles, paragraph boundaries, and useful formatting where practical.
15. Other language directions must not be broken by Chinese-to-English improvements.

### 4.3 Known chapter 1 issue

The user previously tested a case where chapter 2 translated but chapter 1 repeatedly failed. A fix was later implemented, but the user has **not yet retested it**.

Therefore:
- Chapter 1 is an outstanding verification item, not a confirmed resolved issue.
- Reproduce against current HEAD.
- Test chapter 1 plus several later chapters.
- Do not claim the fix works until there is test evidence and the user can verify it in the app.

### 4.4 All four models must be tested

Do not infer that every model works because one model succeeds.

Test all four current models with:
- Short and long chapters.
- Mixed Chinese/English content.
- Unusual punctuation and formatting.
- Large batch counts and chunk boundaries.
- Provider/network failures.
- Rate limits and quota exhaustion.
- Invalid or revoked keys.
- Malformed, empty, or truncated model responses.
- Retry and resume behavior.
- App backgrounding and interruption.

Compare completeness and stability, not just whether a request returns text.

### 4.5 API key management and provider limits

- Users should be able to add and remove their own keys.
- Support multiple keys per model where supported.
- Display meaningful key states such as active, exhausted, limited, invalid, or unavailable when this can be determined reliably.
- Store keys locally and handle them securely.
- Never expose keys in logs, crash reports, screenshots, commits, or user-facing errors.
- Keep setup and key management understandable.
- Prefer free-tier options that do not require payment details when available.
- Provider quotas and free-tier policies can change. Never promise unlimited free usage or assume a provider's current quota is permanent.
- Do not implement cross-model automatic fallback without explicit approval.

### 4.6 Reliability, retry, and performance investigation

When translation fails or stalls:
- Inspect sanitized error categories and provider responses.
- Distinguish network errors, quota/rate-limit responses, invalid keys, malformed output, permanent input errors, and internal app errors.
- Do not retry permanent failures indefinitely.
- Use appropriate bounded retry/backoff for transient failures.
- Verify checkpoint state and batch identity to avoid repeating the same unrecoverable request.
- Measure elapsed time, memory, CPU, and concurrency before optimizing.
- Consider bounded parallelism only after evaluating provider quotas, ordering, cancellation, memory, and rate limits.
- Never maximize concurrency blindly.

## 5. AI EPUB exporter/downloader — priority 2

### 5.1 Strict separation of download types

There are two distinct download paths:

**Native QuickNovel downloader**
- Saves the original Chinese AliceSW novel.
- Must remain independent and unchanged in purpose.

**AI EPUB exporter/downloader**
- Saves only AliceSW novels translated by the app's AI translation feature.
- Must not become a generic replacement for native downloads.
- Must not save the original Chinese novel under the AI identity unless that is explicitly part of the translated EPUB's required source metadata.

### 5.2 Required AI download experience

- Export successful AI-translated chapters into an EPUB.
- Save the EPUB as a novel in QuickNovel's existing Downloads page/library.
- Open and read it using the normal QuickNovel reader.
- Show a visible `AI` tag beside the AI-translated novel title.
- Keep AI identity/source metadata distinguishable from ordinary downloads.
- Never apply the AI tag to normal/native downloads.
- Avoid duplicate entries for the same AI-translated novel.

### 5.3 Cumulative export — approved Option A

The user approved cumulative exports.

Example:
- Export chapters 1–50.
- Later export chapters 51–100.
- The same AI novel should now contain chapters 1–100.

Requirements:
1. Merge new exports into the same AI novel.
2. Reuse valid previously saved translations.
3. Overlapping ranges must not create duplicate chapters.
4. Do not erase valid saved chapters when adding a new range.
5. Preserve original source chapter indexes and order.
6. Support partial and non-contiguous exports.
7. Distinguish the full source chapter count from the number of chapters actually saved in the EPUB.
8. Restore checkpoints and export state after app restart/process death.
9. Avoid duplicate novel entries.
10. Keep metadata, titles, chapter indexes, and AI tag consistent.
11. Handle failed, cancelled, and repeated exports safely.
12. Provide native-downloader-style Pause, Resume, and Stop controls. Pause retains the running job and checkpoints. Stop gracefully completes the current chapter, then finalizes a readable partial AI download from successfully saved chapters; it must not discard completed work.
13. Reopening AI Translate for a novel with an active export must reopen that job's progress screen instead of presenting a second range picker or starting duplicate work.
14. When an AI download is opened from Downloads, refresh the AliceSW chapter list and enqueue a cumulative update. Reuse saved chapter checkpoints and merge newly translated chapters into the same AI download entry.
15. Do not mark missing chapters as saved merely because a later source index exists.
16. Do not treat a partially translated chapter as a valid completed export.

### 5.4 Existing implementation requiring verification

The latest known implementation batch includes:
- Separating full source chapter count from actual saved EPUB section count.
- Restoring original zero-based chapter indexes from checkpoint names such as `ai_translated_<index>.txt`.
- Reader-side AI EPUB validation using actual EPUB section count.
- AI tag in Downloads list/grid for the dedicated AI import source.
- AliceSW-only guard on the reader-side AI EPUB save path.
- A unit test for non-contiguous source indexes.
- SHA-256-derived identity replacing collision-prone `String.hashCode()` for work/fallback novel identity.

These changes are committed, but the last known relevant GitHub Actions run was cancelled and produced no artifacts. Do not describe the exporter as fully build-verified or runtime-verified until a successful current workflow and behavioral checks confirm it.

## 6. General app audit — priority 3

After AI translation and AI EPUB behavior have been verified and stabilized, conduct a broad audit.

Inspect:
- Crashes, exceptions, and ANRs.
- UI responsiveness and main-thread blocking.
- Memory and CPU usage.
- Background work, cancellation, and lifecycle handling.
- Navigation and screen transitions.
- Reader stability and chapter state.
- Downloads, library persistence, and file handling.
- Data restoration after app restart/process death.
- Network failure and retry behavior.
- Loading, empty, error, and completion states.
- Dark/light themes and small-screen layouts.
- Long titles, scrolling, keyboard behavior, and accessibility.
- Battery/network usage and unnecessary repeated work.
- Regressions to existing QuickNovel features.

Fix confirmed defects within the approved scope. Do not treat a general audit as permission to refactor the frozen WTR-Lab integration or unrelated working systems.

## 7. Future goals — not current authorization

These are future possibilities, not active implementation tasks unless the user explicitly prioritizes and approves them.

- Add more AI translation models beyond the four currently implemented.
- Continue improving translation speed and quality after reliability is established.
- Improve translation recovery and usability based on real testing.
- Repair WTR-Lab search in a separate isolated task.
- Improve AliceSW browsing/reading performance only when current evidence shows a real issue.
- Consider additional reading, translation, or download features after current priorities are stable.

Future goals must never be treated as permission to start work automatically.

## 8. Required implementation, review, and testing workflow

Every code task must follow this complete workflow.

### Phase A — establish the baseline
1. Read this bible from the current branch.
2. Verify branch and HEAD SHA.
3. Inspect recent commits and current working-tree/repository state.
4. Read relevant source, tests, build files, and workflows.
5. Reproduce the reported issue where possible.
6. Identify protected systems and shared dependencies that could be affected.

### Phase B — investigate and plan
1. Trace the relevant behavior end-to-end.
2. Identify root cause rather than guessing from symptoms.
3. Look for related mistakes, oversights, edge cases, and UX problems.
4. Define the smallest safe change set.
5. Identify regression tests and build/runtime checks before editing.
6. If the solution requires changing a protected system or expanding scope, stop and ask.

### Phase C — implement and fix
1. Implement the requested behavior.
2. Fix confirmed defects discovered during the investigation when they are within scope.
3. Add/update tests for important logic and previously failing cases.
4. Preserve established architecture and existing working behavior.
5. Keep code, state, and user-visible progress consistent.
6. Do not leave known in-scope defects knowingly unfixed merely to finish faster.

### Phase D — audit the changes
Before committing:
- Review the entire diff, not only the main file.
- Inspect all changed call sites and shared interfaces.
- Check null/empty/error cases and boundary conditions.
- Check duplicate requests, races, cancellation, retries, and stale state.
- Check persistence and restoration.
- Check chapter ordering, metadata, and identity mapping where relevant.
- Check resource/lifecycle handling and background work.
- Check performance, memory, and UI-thread behavior.
- Check small-screen layouts, themes, long titles, and accessibility.
- Check that protected integrations and existing translators were not modified accidentally.
- Remove temporary debug code and never leave secrets in the repository.
- Fix issues found in this review if they are within scope; otherwise document and ask before proceeding.

### Phase E — verification
Run the most relevant checks available:
1. Focused unit tests.
2. Related module tests.
3. Static analysis/lint where configured.
4. Correct Android build variant/workflow for the target branch.
5. Integration/runtime checks for the changed feature.
6. Device/emulator testing when available.
7. Regression checks for nearby working features.

If a check fails:
- Inspect the actual failure and logs.
- Determine whether it is caused by the change, pre-existing code, environment, or infrastructure.
- Fix in-scope code defects and rerun the necessary checks.
- Do not hide, bypass, or mislabel a real failure.
- If the environment prevents verification, state exactly what could not be tested.

A commit being created, pushed, or queued does not mean tests/build passed. A successful build does not prove runtime behavior.

### Phase F — commit and maintain the bible
- Keep related code and test changes together where practical.
- Update the relevant status/backlog and Change log in this file in the same commit as every code/test/build-configuration change.
- Record exact tests, commands/results where useful, workflow status, artifact status, and limitations.
- Do not claim a code fix was tested if only the documentation was updated.

### Phase G — final report to the user (required)

After implementation, provide a concise but substantive report containing:

1. **What changed:** files/features and user-visible behavior.
2. **What was found:** mistakes, oversights, root causes, and risks discovered during review.
3. **What was fixed:** the actual fixes applied, including related in-scope fixes.
4. **Tests:** exact relevant tests/checks and pass/fail/not-run status.
5. **Build status:** whether the correct GitHub Actions workflow was queued, running, successful, failed, or cancelled.
6. **Artifact:** whether an APK was actually produced; provide its verified artifact/download link only if it exists.
7. **Remaining issues:** anything unverified, blocked, or requiring user/device testing.
8. **GitHub links:** provide the commit link and a direct GitHub Actions run/build-status link for the relevant commit. If no workflow ran, provide the repository Actions page and explicitly say no run was triggered/found. Never invent a run URL or claim a build passed based only on a commit.

The user expects this review-and-fix workflow as the normal standard, not as an optional extra.

## 9. Current branch and verification snapshot

Snapshot date: **2026-12-31**. This snapshot was refreshed from GitHub after the latest successful build.

- Branch: `feature/ai-translation-modes`
- Verified application source commit: `7e64cc5033e2f74a65986eb07a5730422646f3a3`.
- Latest completed verification: run `53026660756`, conclusion **success**.
- Both jobs passed: JVM unit tests, Android Lint, debug APK assembly/upload, and expanded AliceSW live API/rendered-reader smoke test.
- Verified artifact: `quicknovel-ai-translation-debug`, artifact ID `18355860985`, ZIP size 60,621,207 bytes, expires 2027-03-31.
- Extracted APK: 97,384,080 bytes; SHA-256 `a0b21313846fae6187c3f28cf245e577e4346e1671ed7c19ef0358b494d7cdf8`.
- APK ZIP and APK archive integrity checks passed. The APK is available from the artifact attached to run `53026660756`.
- Live AliceSW smoke checks passed for categories, recent/popular catalogues, Chinese/English search, current `/books/{book_no}` route, internal-ID lookup, 182-chapter catalogue, public reader fallback for chapters 1–3, and the expected authentication gate on chapter 4.
- JVM regression tests include current catalogue response parsing and single-chunk AI translation ID recovery.
- Android Lint reports 562 warnings and 2 hints; 114 existing MissingTranslation entries are filtered by the reviewed baseline. There are no new Lint errors. Do not describe this as a zero-warning audit.
- Bouncy Castle dependencies inherited from PDFBox are explicitly upgraded from 1.72 to 1.87; the static TrustAllX509TrustManager Lint finding remains in the dependency report and is documented for follow-up.
- The user has not yet installed this APK. Physical-device/emulator acceptance, the user's actual four AI-model credentials, and full AI EPUB pause/stop/resume behavior remain unverified.
- Always inspect current HEAD and current Actions state before further implementation or reporting.

Useful links:
- Branch: https://github.com/Karim8826/QuickNovel/tree/feature/ai-translation-modes
- Project bible: https://github.com/Karim8826/QuickNovel/blob/feature/ai-translation-modes/AGENTS.md
- Actions for this branch: https://github.com/Karim8826/QuickNovel/actions?query=branch%3Afeature%2Fai-translation-modes
- Recorded cancelled workflow run: https://github.com/Karim8826/QuickNovel/actions/runs/50781170596

## 10. Current status and prioritized backlog

These are outstanding verification tasks, not proof that every item is currently defective. Reproduce issues against current HEAD before changing code.

### Priority 0 — AliceSW catalogue compatibility
- [x] Update public book routing to `/books/{book_no}` and resolve public book numbers to internal API IDs.
- [x] Support current/wrapped catalogue response records and nested book objects.
- [x] Prevent metadata-translation failure from removing catalogue cards; preserve the original title and avoid waiting for the offline model during catalogue loading.
- [x] Add safe request/parse diagnostics without logging credentials.
- [x] Verify categories, recent/popular catalogues, Chinese/English search, book details, 182 chapter entries, current public book route, reader fallback for chapters 1–3, and chapter 4's authentication gate in live CI smoke tests.
- [ ] User to install the latest APK and confirm the AliceSW catalogue loads in the Android app; collect a new logcat if it does not.

### Priority 1 — AI translation
- [ ] Reproduce and verify the chapter 1 fix; user has not retested it.
- [ ] Test all four implemented models.
- [x] Fix a confirmed cache-integrity oversight: complete and partial AI translation caches now reject chunks that still contain obvious untranslated source-language text; invalid partial chunks are cleared for retry while valid checkpoints are retained. Regression tests passed in run `53026660756`.
- [ ] Verify complete Chinese-to-English coverage, including mixed-language chapters.
- [x] Recover a single-item translation batch when exactly one chunk was requested and exactly one translation is returned with an unexpected ID; multi-item batches still reject mismatched IDs. Regression tests passed in run `53026660756`.
- [ ] Detect missing, duplicated, reordered, or truncated multi-item batches.
- [ ] Verify retry/backoff and meaningful recovery from repeated failures.
- [ ] Verify output-limit and repeated malformed-response batch splitting against the four live model APIs.
- [x] Correct request-size recovery: split explicit HTTP 413 and size-specific HTTP 400 responses; do not recursively split unrelated HTTP 400 configuration errors. Unit coverage passed in run `53026660756`.
- [x] Correct offline cache behavior: allow a validated completed translation to open when no usable provider key remains. Build verification passed in run `53026660756`.
- [ ] Verify Cloudflare automatic quota failover across different Account IDs and no failover between keys sharing the same Account ID.
- [ ] Verify multiple keys per model, persistence, status reporting, and quota handling.
- [ ] Measure translation speed, memory, CPU, and reader responsiveness.
- [ ] Verify interruption, cancellation, app restart, and resume.
- [ ] Confirm existing non-AI translators still work.

### Priority 2 — AI EPUB exporter
- [ ] Verify new Pause/Resume/Stop controls and persistent active-job rediscovery.
- [ ] Verify Stop finalizes a readable partial EPUB and later re-export resumes without duplicate translation.
- [ ] Verify opening an AI download refreshes and merges newly published chapters into the same entry.
- [ ] Run the relevant unit tests, including non-contiguous checkpoint-index restoration.
- [x] Run the correct Android build workflow on current application source commit `7e64cc5033e2f74a65986eb07a5730422646f3a3`; JVM tests, Lint, APK build/upload, and live AliceSW smoke all passed in run `53026660756`.
- [x] Verify the APK artifact exists, download it, extract it, and validate both ZIP archives before offering the link.
- [ ] Export chapters 1–50 and verify one AI entry appears in Downloads.
- [ ] Export chapters 51–100 and verify the same entry contains chapters 1–100 in correct order.
- [ ] Export overlapping ranges and verify no duplicate chapters or entries.
- [ ] Export non-contiguous ranges and verify original source indexes.
- [ ] Restart the app between exports and verify restoration.
- [ ] Test graceful Stop during fetching, translation, pause, and EPUB finalization; verify partial chapters remain readable and resume skips completed checkpoints.
- [ ] Test Pause/Resume across Activity recreation, app backgrounding, and process restart.
- [ ] Verify reopening the Novels-page AI Translate action discovers an active job and reopens its progress.
- [ ] Verify opening an AI download discovers newly published AliceSW chapters, translates only missing chapters, and updates the existing EPUB entry.
- [ ] Test retry, duplicate export requests, and partial failures.
- [ ] Verify normal reader compatibility and AI tag behavior.
- [ ] Verify native Chinese download remains independent and unchanged.
- [ ] Verify ordinary downloads are not mislabeled as AI.

### Priority 3 — general app audit (in progress)
- [x] First audit batch: cancellation propagation in shared suspend helpers, API rate-limit locking, AI translation failure visibility/retry, and bounded reader prefetch preparation. JVM tests/build and AliceSW live smoke passed in run `51095071620`.
- [x] Native WorkManager payload recovery: request metadata is persisted outside WorkManager's 10 KB input limit and referenced by durable input data; payload is retained through retries and removed only after successful processing. JVM serialization/BitSet tests passed in run `51095071620`; process-death device acceptance remains pending.
- [x] Native downloader cancellation returns in-memory status to Idle while preserving incomplete chapter checkpoints.
- [x] Reader chapter expansion can retry after transient errors; cancellation clears loading state under NonCancellable cleanup.
- [x] AI EPUB Stop with zero completed chapters reports honestly and avoids building an empty EPUB; existing saved checkpoints are detected before deciding whether a partial EPUB exists.
- [x] Pending WorkManager payloads are isolated in a dedicated preferences file excluded from cloud/device backup; network-dependent jobs wait for connectivity, while local imports do not unnecessarily require connectivity.
- [x] Download library restore continues past one damaged metadata record; download actions guard missing IDs.
- [x] AI translation locking is per novel/language pair, allowing independent novels to translate concurrently without racing context for the same novel.
- [x] Android Lint blocker fixes in progress: API-23-safe collection operations, explicit notification permission handling, and predictive-back handling.
- [x] AI credentials now reuse one encrypted SharedPreferences/MasterKey instance instead of rebuilding it on every getter.
- [x] Reader AI translation now passes the actual chapter index directly rather than inferring it from the first text span.
- [x] Commit and verify the Lint baseline; 114 existing MissingTranslation entries are filtered and remain visible as documented debt. Latest report: 562 warnings, 2 hints, and no new Lint errors.
- [ ] Review remaining cancellation handling, WorkManager/native download recovery, crashes, ANRs, memory/CPU, UI responsiveness, and background work.
- [ ] Review navigation, reader, downloads, persistence, and error states.
- [ ] Review small-screen UI, themes, long titles, scrolling, and accessibility.
- [x] Upgrade PDFBox's transitive Bouncy Castle Java 8 artifacts from 1.72 to 1.87 and pass JVM tests/Lint/build. The static TrustAllX509TrustManager finding still appears in Lint for bcpkix 1.87; do not suppress it without confirming whether the class is reachable/used.
- [ ] Review remaining high-risk dependency warnings and confirm the Bouncy Castle trust-manager code is not reachable in the packaged app.
- [ ] Regression-test existing working features affected by shared changes.
- [ ] Complete the audit, verify a fresh APK artifact, then hand the app to the user for device acceptance testing.

### Android background-work compatibility note (research 2026-12-22)
- Android 15 applies a shared six-hour-per-24-hour limit to `dataSync` foreground services for apps targeting API 35+; Android 16 also applies JobScheduler quotas to jobs running alongside a foreground service, including long-running WorkManager workers. WorkManager may reschedule long-running work when limits are reached.
- The current download/export workers are designed to be interruptible: native downloads persist payloads and chapter files, AI EPUB exports persist per-chapter checkpoints, and cancellation is propagated without deleting recovery state. This is not a promise of unlimited background execution.
- Test long-running jobs on Android 15/16, including shortened timeout/quota scenarios. If real-device UX is degraded, evaluate JobScheduler user-initiated data transfer jobs for user-triggered downloads; keep AI translation/EPUB processing checkpointed.
- References: https://developer.android.com/develop/background-work/background-tasks/data-transfer-options and https://developer.android.com/develop/background-work/services/fgs/timeout and https://developer.android.com/about/versions/16/behavior-changes-all.

### Android Lint findings — run 51099131464 (2026-12-22)
- JVM unit tests passed and AliceSW live API smoke passed; the build job failed at Android Lint before APK assembly.
- Lint reported 127 errors: 121 incomplete translations (pre-existing missing Russian/Spanish/Turkish translations), four API-compatibility findings, one missing notification permission guard, and one predictive-back finding. This batch fixes the six runtime/API findings; new English-only strings are marked non-translatable.
- Lint also reported 581 warnings and two hints. High-risk findings are being reviewed; legacy translation/accessibility/manifest/dependency warnings will be captured in a committed baseline so future new issues fail CI.
- The report artifact is available from [run 51099131464](https://github.com/Karim8826/QuickNovel/actions/runs/51099131464); artifact ID `17562849678`.
- BouncyCastle trust-manager findings originate in the PDFBox transitive dependency; confirm dependency path and keep network TLS verification in the app's own HTTP stack unchanged.

### WTR-Lab search — isolated repair committed; runtime acceptance pending
- [x] Isolated search request/parser repair committed in `dce0c1ac6fe8d581092c3d1f3d5c29ce0afd1cf8`; uses the upstream `text=` query parameter and URL-encodes reserved characters.
- [x] Focused WTR-Lab search unit tests are included in the passing JVM test suite on baseline run `51084643075`.
- [ ] Verify actual WTR-Lab search on a device/account.
- [ ] Do not modify login, embedded browser, persistent session, catalogue, novel loading, or chapter reading. Provider-specific WTR-Lab code remains frozen; shared reader safety changes are generic.

## 11. Change log

### 2026-12-22 — Android Lint blockers, encrypted settings cache, and reader index hardening (CI pending)
- Replaced API-24-only map/set methods in the reader, AI settings/context, and AliceSW catalogue merge. Pre-push review caught two missed one-line call sites and corrected them before the next build.
- Added explicit POST_NOTIFICATIONS and app notification-enabled checks before posting normal download notifications.
- Moved reader back handling to OnBackPressedDispatcher/OnBackPressedCallback for predictive-back compatibility while preserving volume-key handling.
- Cached EncryptedSharedPreferences and its MasterKey to avoid rebuilding encryption infrastructure on every settings/key-status read.
- Marked new English fallback resources non-translatable and moved AI reader labels out of hardcoded layout text. The model settings now explain free-tier-only/no-paid-fallback behavior and Gemini free-tier data-use terms.
- Passed the actual chapter index explicitly into the reader translation function instead of deriving it from the first text span; added a Chinese-source non-empty-content regression test. The first compile caught a missing parameter at the call site; the signature and caller are now updated together.
- Escaped the Gemini privacy notice apostrophe for Android resource parsing. A broad placeholder edit was caught in review and corrected: only the two update-version placeholders are positional; backup/logcat placeholders remain single-argument `%s`.
- Replaced default-locale-sensitive formatting/case conversions in app and vendored EPUB/UMD parsing code with Locale.US/Locale.ROOT.
- Added a one-time Lint baseline generation step. The generated baseline must be reviewed and committed; do not regenerate it on every build.
- JVM tests and AliceSW live smoke passed in run [51099131464](https://github.com/Karim8826/QuickNovel/actions/runs/51099131464); Lint blockers and legacy translation debt are being addressed in this batch.


### 2026-12-22 — Download scheduling, state recovery, and Android Lint (JVM tests passed; Lint baseline pending)
- Pending WorkManager payloads now use a dedicated SharedPreferences file excluded from cloud/device backup, avoiding stale restored requests when WorkManager's database is not restored.
- Native download and bookmark-refresh jobs now wait for a connected network; local file imports do not unnecessarily require connectivity.
- MainActivity initializes BookState after its base onCreate call; BookState restores each download record independently so one damaged record cannot abort the rest of library restoration.
- Download screen actions no longer force-unwrap nullable book IDs or map entries.
- AI translation mutex is now per novel/language pair, preserving same-novel context ordering while allowing independent novels to translate concurrently.
- Added an Android Lint CI step and report artifact. Build/lint verification pending.
- Android 15/16 long-running WorkManager quota behavior is documented above; runtime testing is still required.
- Pre-push review caught and corrected a malformed per-record restore wrapper, remaining nullable-ID force unwraps, and the missing device-transfer backup exclusion before this batch was pushed.


### 2026-12-22 — Reader expansion and empty AI EPUB stop recovery (CI verified)
- Chapter expansion now removes its in-flight marker when a transient error or cancellation occurs. Failed expansion becomes a retryable reader error instead of being permanently cached as end-of-book; a failed expansion is not retried in a tight loop.
- Chapter loading cleanup now uses `NonCancellable` so cancellation cannot leave a permanent loading marker.
- AI EPUB export now checks for any valid saved chapter checkpoint before finalizing a user-stopped job. If none exist, it returns a successful stopped state with `partial_epub_saved=false`, rather than failing repeatedly on an empty EPUB.
- Activity text/state distinguishes a saved partial EPUB from a stop before any chapter completed; re-running the export reuses saved chapter checkpoints.
- CI run [51096512504](https://github.com/Karim8826/QuickNovel/actions/runs/51096512504) passed JVM unit tests, debug APK build, artifact upload, and AliceSW live API smoke. Artifact ID `17561924254`, size `63,942,757` bytes, SHA-256 `99b91d126e0c8e002f137e22953c1b9ca75865aa943e3d572f635c0e90bbef95`. Device-level acceptance remains pending. WTR-Lab provider-specific code remains untouched.


### 2026-12-22 — Durable WorkManager payloads and native cancellation recovery (CI verified)
- Replaced the process-local `ConcurrentHashMap` payload handoff with serialized, durable payload records in app SharedPreferences. WorkManager input now contains only a stable payload key, so the 10 KB WorkManager Data limit is not exceeded and the request can be reconstructed after Android kills the process.
- Payloads are committed before enqueue, retained while work is running/retrying, and removed only after successful completion or terminal failure. Missing payloads now fail explicitly instead of silently returning success. Refresh-download and bookmark-refresh batches use the same durable path.
- Implemented the previously unreachable `DownloadFileWorkManager.download()` method; it no longer throws `NotImplementedError`.
- Native downloader cancellation now resets the active in-memory state to `Idle` while preserving pending chapters and completed file checkpoints, so a rescheduled worker can resume in the same process.
- Added pure JVM coverage for serialized payload round-tripping and selected-chapter BitSet restoration.
- Removed unreachable AI context-cache branches and stopped including raw provider exception messages in diagnostic events.
- CI run [51095071620](https://github.com/Karim8826/QuickNovel/actions/runs/51095071620) passed JVM unit tests, debug APK build, artifact upload, and AliceSW live API smoke. Artifact `quicknovel-ai-translation-debug`, ID `17562633601`, 63,930,554 bytes, SHA-256 `b00854c2eaa7bd2956334102d33d06ad4b5ca0f1f75b352a7e30db7cee2face7`. Device-level process-death acceptance remains pending; this does not complete the general application audit.


### 2026-12-22 — General application audit: cancellation and reader loading (implementation committed; CI pending)
- User explicitly authorized the general application audit before device installation/testing. This is the first source-audit batch; it is not a declaration that the full audit is complete.
- Baseline inspected: branch `feature/ai-translation-modes`, HEAD `d585af57220a92811410539cd7f235c839609293`. The baseline Actions run `51084643075` passed JVM tests, debug APK assembly/upload, and the AliceSW live API/rendered-reader smoke test.
- Confirmed that shared suspend helpers converted `CancellationException` into ordinary failures/results. Updated `safeApiCall`, `safeAsync`, `launchSafe`, and `ioWorkSafe` to propagate cancellation. Added a cancellable Result wrapper for API repository operations.
- Confirmed that `APIRepository` manually unlocked a rate-limit mutex from a `finally` block even when a cancelled coroutine had not acquired it. Replaced manual lock/unlock with structured `Mutex.withLock`; also corrected the rolling cache boundary so its actual maximum matches `cacheSize`.
- Confirmed that AI reader translation failures returned original source text and made the chapter appear loaded. The reader now propagates AI translation failure into its existing persistent failed-chapter row, whose tap action retries the chapter.
- Reduced reader prefetch serialization: bounded chapter fetch/parse preparation to three concurrent loads, made the requested-index set thread-safe, and moved image retrieval/translation outside the Markwon parse mutex. AI chapter context/checkpoint ownership remains serialized inside `AiTranslationManager`; this batch does not remove that safeguard.
- Added cancellation propagation to chapter loading, legacy translation, reader opening, native download execution, and WorkManager refresh operations.
- Added regression tests for cancelled API rate-limit waiters and suspend cancellation. Current-batch JVM tests/build are pending; do not describe these changes as verified until the new Actions run completes.
- CI run `51092131509`: AliceSW live smoke passed, but Kotlin compilation failed because `Toast` was still referenced by the language-model download error handler after its import was removed. Restored the import; the follow-up CI run is pending.
- CI run `51092835254`: Kotlin production and test compilation succeeded, the AliceSW live smoke passed, and 82 JVM tests ran; one new test failed because it asserted exception object identity across `withContext(Dispatchers.IO)`. The assertion now checks cancellation propagation/type instead; rerun pending.
- Follow-up source review also moved chapter expansion inside the chapter-load `try/finally`, so cancellation while waiting for expansion cannot leave a permanent loading marker, and changed missing translated paragraphs from silent omission into a visible chapter failure.
- Further audit remains required, including durable WorkManager payload restoration after process death, native download lifecycle, AI EPUB stop/resume/merge acceptance, provider key tests, navigation/settings/storage/performance review, and full WTR-Lab search runtime acceptance.
- WTR-Lab was not modified in this batch. The previously committed isolated search repair remains the only WTR-Lab code change permitted.


### 2026-12-22 — Align WTR-Lab search with working upstream provider (verification pending)
- Compared the fork's current `WtrLabProvider.search()` with the upstream `LagradOst/QuickNovel` implementation on `master` (upstream provider file at blob `f10fd7e5438b8bef9fff5e233de4d593e3fa6918`; source search implementation is `/en/novel-finder?text=...`).
- Confirmed the fork had diverged in three relevant ways: it used `q=` instead of upstream `text=`, issued up to ten sequential page requests, and used custom card selectors instead of upstream's `.series-list>div` parser.
- Replaced only the WTR-Lab search request/parser with the upstream single-request `text=` implementation, retaining safe URL encoding and blank-query handling. Removed the now-unused search pagination delay import.
- Updated the focused search URL tests to assert the upstream `text=` parameter and reserved-character encoding. Existing cover placeholder tests remain.
- The provider change, focused tests, and this bible entry are consolidated into one atomic multi-file commit based on the branch head before this repair. A final diff audit caught and corrected a malformed function-declaration boundary introduced during the first scripted replacement before the final commit was published.
- Final consolidated code-and-test commit: `dce0c1ac6fe8d581092c3d1f3d5c29ce0afd1cf8`. GitHub did not create a push workflow run for the force-updated ref, so a documentation-only follow-up commit is being used to trigger CI against the identical application source tree.
- Verification pending: inspect the final branch diff, run focused WTR-Lab unit tests, full JVM tests, debug APK build, and confirm the uploaded artifact. A passing build alone does not confirm live WTR-Lab search; runtime search must still be checked.
- No WTR-Lab login, embedded browser, persistent session, catalogue browsing, novel loading, or chapter-reading code was changed.
- Historical correction: the earlier December 22 assumption that `q=` was canonical was superseded by direct comparison with the working upstream implementation at the user's request. Do not retain `q=` solely because of the earlier investigation.


### 2026-12-22 — Rejected WTR-Lab query-parameter reversal; symptom investigation remains open
- A follow-up audit of the December 18 branch history and current Novel Finder references showed that `q=` had deliberately been restored as the canonical Novel Finder parameter in commit `ceadc6079bd7775c0f9bc11295a17b75694a90bc`; the user subsequently reported WTR-Lab working. Third-party current Novel Finder scripts also preserve `q` as a supported URL parameter. The earlier assumption that `text=` was correct relied on an older upstream provider and was not sufficient evidence for changing the current integration.
- Reverted the premature `q` → `text` change and restored the matching regression test. The temporary commit `09d3c9bf5cfe030ae082d1726b84071ad07d6da5` must not be treated as a WTR-Lab fix.
- The supplied diagnostic log shows WTR-Lab search running through pages 1–10 and parsing ten unique cards per page; it does not record the query string, result titles, or the visible UI outcome. This proves requests and card parsing ran, but does not prove that the results matched the user's query or were displayed correctly.
- Next step: establish the exact visible failure (no results, unrelated results, or progress/spinner not completing), then trace only that failing path. Do not change the canonical `q` parameter again without live evidence. Focused test/build for the restored source is pending.
- No WTR-Lab protected functionality outside search was modified.

### 2026-12-22 — Isolated WTR-Lab search query repair (verification pending)
- Compared the current search implementation with the upstream QuickNovel WTR-Lab provider and the site's current Novel Finder documentation.
- Found a concrete request regression: the app generated `/en/novel-finder?q=...`, while the upstream provider uses the site's `text` search parameter. The diagnostic export showed the app parsing ten cards per page across ten pages, which is consistent with the page returning results while the intended text filter is not being applied.
- Corrected only the WTR-Lab search URL builder to send `text=` and updated the URL regression test. Search card parsing, pagination, request client, authentication, cookies, embedded browser, catalogue, novel loading, and chapter reading were not changed.
- Focused JVM test and Android workflow verification are pending. A real-device search with a known title/author is still required to confirm returned results match the query.
- No WTR-Lab protected functionality outside search was modified.

### 2026-12-22 — Partial-stop notification consistency
- Continued the same stop-path audit after fixing the Activity's terminal state. The worker's terminal notification still said “AI EPUB ready” for a user-stopped partial export, contradicting the screen.
- Updated the terminal notification title and message to explicitly say “Partial AI EPUB saved” and report the number of completed chapters for a stopped job; full completion keeps the existing ready message.
- This correction is source-only until the latest commit's Actions workflow passes. No runtime/device test is claimed.
- No WTR-Lab files or behavior were changed.

### 2026-12-22 — Partial-stop result semantics audit
- A second review of the exporter found a user-visible state bug: the worker finalized an EPUB after a cooperative Stop and wrote progress stage `stopped`, but returned a generic success with no terminal output marker. The Activity treated every SUCCEEDED WorkInfo as a full completion, showing 100% and “EPUB ready” for a partial export.
- Fixed the worker to return `stopped_by_user` in WorkManager output data. The Activity now renders a distinct “Partial EPUB saved” state, keeps the actual completed-range percentage, and explains that saved chapters remain available. The stopped state is also saved across Activity recreation.
- This is a source-level correction; the in-progress build for commit `46ccf20822f271271985516de96b099b2f8865ea` does not include this additional fix. A new build must verify both this change and the prior compile-collision correction.
- Runtime verification of stopping mid-chapter, partial EPUB readability, and resuming remaining chapters is still pending.
- No WTR-Lab files or behavior were changed.

### 2026-12-22 — Follow-up compile failure diagnosis and correction
- Inspected the complete failed Actions job log for run `51001738166` (commit `596813152e44c9b158e09f78ecf79ddbaad9078a`). The failure was not a WorkManager API issue: Kotlin reported conflicting local declarations named `existing` at lines 374 and 391 in `AliceSWAiExportActivity.kt`.
- Root cause: the discovery query stored a `Pair<WorkInfo, Pair<Int, Int>>` in `existing`, then destructured the same identifier into a second local `existing`. This was a compile-time naming collision introduced in the attempted fix.
- Corrected the discovery code to use one unambiguous `activeWorkInfo` value. It still filters to RUNNING/ENQUEUED/BLOCKED work and requires valid start/end range tags before reopening the job.
- Verification for failed run `51001738166`: live AliceSW API/rendered-reader smoke test **passed**; Kotlin compilation **failed**; JVM unit-test task **failed before tests could run**; APK build and artifact upload **skipped**; artifact **none**. Do not treat this run as a successful verification.
- A new Actions run must compile the corrected code, execute JVM tests, build the debug APK, and upload/verify the artifact before this batch is called build-verified. Activity/worker runtime controls and physical-device behavior remain unverified until tested.
- This failure is recorded explicitly so a future agent does not repeat the false assumption that the preceding tag-based correction compiled.
- No WTR-Lab files or behavior were changed.

### 2026-12-22 — AI download lifecycle and freshness controls (implementation queued for verification)
- User confirmed Stop must finalize the partial AI download rather than discard it. Pause must retain the active job and completed checkpoints.
- Source review found the exporter used WorkManager cancellation as its only in-screen control. Cancellation throws out of the worker before EPUB finalization, so completed chapter checkpoints could exist without a refreshed, readable partial EPUB.
- Added persistent cooperative pause/stop commands keyed by WorkManager request ID. The worker pauses between chapters, resumes from persisted checkpoints, and on Stop finishes the current chapter before finalizing the EPUB from saved chapters. User Stop does not cancel the WorkManager request.
- Added Pause/Resume and Stop-and-save controls to the progress screen. The Activity searches tagged WorkManager jobs by AliceSW book URL and reopens an existing RUNNING/ENQUEUED/BLOCKED job rather than showing a new chapter-range picker.
- Added an AI-download open hook in the EPUB reader to enqueue a cumulative AliceSW refresh from chapter zero through the latest source chapter. Existing chapter checkpoints are reused and the same AI download identity is rebuilt with newly translated chapters. Native Chinese downloads are not included in this hook.
- Pause/stop are cooperative at chapter boundaries: a provider request already in progress is allowed to finish so its result can be checkpointed safely. Stop then finalizes the saved partial EPUB.
- Initial verification exposed a Kotlin compile failure: Activity attempted to read `WorkInfo.inputData`, which is not part of the WorkInfo API. Fixed discovery by querying a book-specific WorkManager tag and recovering the range from explicit request tags; WorkInfo now supplies only its supported tags, progress, state, and output fields.
- A follow-up concurrency review also found that range-specific unique work names allowed an open-triggered full refresh to run beside an active partial export. All export ranges now share one unique work name per novel, so WorkManager keeps one active exporter per book and avoids overlapping chapter translation.
- The previous run `50970819053` failed at Kotlin compilation and produced no APK. Its live AliceSW API/rendered-reader smoke test passed. The corrected source still requires a new complete workflow; no build or runtime success is claimed yet.
- Review also corrected duplicate requirement numbering in this section.
- No WTR-Lab files or behavior were changed.


### 2026-12-21 — Deep AI translation audit and recovery fixes
- Reviewed the latest AI translation implementation and current provider API documentation for Gemini, Cohere, Groq, and Cloudflare Workers AI.
- Found that request recovery split only HTTP 400 responses, while Cloudflare documents request-too-large as HTTP 413. The previous behavior also split unrelated HTTP 400 errors, wasting retries on permanent request/configuration failures.
- Added a request-size classifier. Explicit HTTP 413 responses and size/context-specific HTTP 400 responses are now eligible for recursive batch splitting; unrelated HTTP 400 responses fail directly. Added unit coverage for size-specific and non-size-specific examples. During review of the classifier, found and corrected raw-regex escaping that prevented numeric Cloudflare error codes 3036/3040 (and request-size code 3006) from matching reliably.
- Found that a validated completed translation cache could still be blocked by the no-usable-API-key guard. Cached chapters now remain readable offline when all keys are missing, invalid, or exhausted; uncached translation still requires a usable key.
- Latest pre-fix verification: run `50862866905` succeeded (JVM tests, debug APK build/upload, AliceSW live API/rendered-reader smoke test). Artifact `17464993654` was verified. The current review-fix build is pending.
- Research note: Gemini recommends bounded exponential backoff for transient 408/429/5xx/network failures and not retrying permanent 400/401 errors; Cohere exposes explicit completion/output-limit/error finish reasons; Cloudflare identifies request-too-large (3006/413), account daily allocation (3036/429), and temporary capacity (3040/429). These distinctions inform the request/retry handling and future provider test matrix.
- Remaining provider-specific verification: actual translation with user keys, all four model paths, output truncation, account-level quota/failover, retry-after behavior, and chapter 1.
- No WTR-Lab files or AliceSW source-provider implementation were changed.

### 2026-12-21 — AI translation cache integrity audit
- Further hardened Cloudflare multi-key handling: quota-exhausted status now applies to every saved token paired with the same Account ID, and resetting one token's status resets the account group. Automatic fallback tracks attempted Account IDs so it never retries a second token for an already exhausted account.
- Added regression coverage for account-group matching and avoiding repeated attempts to the same Cloudflare account. Live multi-account behavior still requires testing with real paired account credentials.
- Found another reliability issue: output-limit and repeatedly malformed structured responses retried the same batch without reducing its size. Output-limit responses now split immediately; other format failures split after bounded retries, down to individual chunks.
- Tightened OpenAI-compatible response parsing so content-filter and tool-call finish reasons cannot be mistaken for completed translations.
- Found a key-rotation oversight: Cloudflare quota rotation was disabled unconditionally even though each saved token can be paired with a different Cloudflare Account ID. Automatic quota failover now considers only credentials belonging to a different account; same-account tokens are not wasted against an account-level exhausted allocation.
- Added policy/parser regression tests for account-aware Cloudflare quota rotation and incomplete finish reasons. Live provider behavior still requires real-key testing.
- Found a confirmed completeness gap: complete translation-cache validation checked only paragraph count and non-empty output, so a cached translation containing substantial untranslated Chinese could be returned as successful.
- Found a related checkpoint issue: partial-cache loading retained non-empty but untranslated chunks. The final chapter integrity check then failed, but those bad chunks remained checkpointed and would be reused on retry, preventing recovery.
- Updated full-cache validation to apply the source/target-language integrity check before accepting cached translations.
- Updated partial-cache restoration to invalidate only blank or obviously untranslated chunks, preserving valid completed chunks so retries can translate missing/incomplete portions. Incompatible checkpoint shapes are still rejected.
- Added regression tests for full-cache rejection, short proper-name tolerance, valid Chinese target-language output, selective partial-checkpoint invalidation, and mismatched checkpoint shape.
- No WTR-Lab or AliceSW source-provider code was changed.
- A first follow-up review caught malformed escaped newline characters in two function declarations before the build completed; these declarations were corrected in the next commit. The resulting build run must be checked before declaring this batch verified.


### 2026-12-21 — User-approved project bible finalized
- Incorporated the user's explicit review decisions:
  - Keep the four currently implemented AI models for now, while allowing additional models to be added later.
  - Priority order: AI translation first, AI EPUB exporter second, general app audit third.
  - Freeze WTR-Lab completely except for its search function.
  - Keep future goals in a separate section.
- Clarified the end goal: a stable, smooth QuickNovel app with reliable AliceSW and WTR-Lab reading, complete AI translation, and persistent AI-translated downloads.
- Added explicit requirements to inspect for mistakes and oversights, fix confirmed in-scope defects, review the complete diff, and test for regressions before considering work complete.
- Added the user's normal final-report requirements: what changed, what was found, what was fixed, test/build outcomes, remaining issues, commit link, direct GitHub Actions build-status link, and verified APK artifact link when available.
- Added explicit guidance for cancelled/failed/no-run workflows and prohibited invented build/artifact links.
- Updated the WTR-Lab rule from the older broad freeze wording to the user's precise current instruction: no WTR-Lab changes other than isolated search repair.
- No application code was changed in this documentation-only update.

### 2026-12-21 — Earlier project bible and handover
- Expanded the prior short coding-rules document into a project handover with project history, protected systems, user requirements, AI EPUB implementation notes, verification snapshot, and prioritized backlog.
- Recorded the then-known Actions run `50781170596` as cancelled with zero artifacts.
- Recorded that AI EPUB runtime behavior and the chapter 1 translation fix still required verification.

### 2026-12-21 — AI EPUB cumulative download and identity implementation batch
- Added cumulative AI EPUB handling so later chapter ranges are intended to merge with existing saved chapter checkpoints for the same AliceSW novel.
- Updated download-state restoration to read original zero-based chapter indexes from AI checkpoint filenames rather than assuming saved chapters form a continuous range starting at zero.
- Separated source chapter count from actual EPUB section count in AI EPUB metadata.
- Updated reader-side AI EPUB cache validation to use EPUB section count rather than the highest source chapter index.
- Added an AI title marker to the Downloads list and grid for the dedicated AI import source.
- Restricted the reader-side AI EPUB save path to AliceSW novels.
- Added a unit test for restoration of non-contiguous source chapter indexes.
- Replaced URL `String.hashCode()` use for AliceSW export work identity and fallback translation identity with a truncated SHA-256 digest.
- Commits in this work batch:
  - `4202c214faa742c14177ea9067ec7c3d9e7fcbe4`
  - `21995d0d69066320666de3fe5d50a2e3b1cf5dac`
  - `21b692876ee8a74689bf8dcec70b8b9e039b65cc`
  - `15d69e465517dc0cc01e3609b8451532c7dc932c`
- Verification recorded at the time: Actions run `50781170596` was cancelled with zero artifacts. Successful build/test, live AliceSW smoke test, APK artifact, and physical-device/emulator runtime verification were not confirmed.


### 2026-12-22 — Fix latest AI EPUB build-blocking Kotlin clash
- The latest branch-head workflow, run `51005808705` for commit `a719a58063f0848dfafedb57e16833c8e09e07ce`, failed at `:app:compileDebugKotlin`. The independent live AliceSW API/rendered-reader smoke job passed.
- Exact compiler error: `AliceSWAiExportActivity` declared a mutable Compose-backed property named `paused`, which generates a JVM setter `setPaused(boolean)`, and also declared a Kotlin method `setPaused(Boolean)`. Both compile to the same JVM signature. This is a source naming collision, not a dependency or environment failure.
- Renamed the explicit command method and its call site to `updatePauseCommand(Boolean)`; the `paused` state property remains unchanged. This preserves the existing pause/resume behavior and removes the JVM signature collision.
- The failed run produced no APK artifact. The corrected source and this bible entry are committed together; the replacement Actions run must pass Kotlin compilation, JVM unit tests, debug APK assembly, and artifact upload before the build is considered complete.
- The worker review confirms it checks the persisted pause/stop command between chapters, keeps existing translated chapter checkpoints, skips chapters whose checkpoint validates, and finalizes the EPUB from saved checkpoints after a user stop. Device-level pause/stop and partial EPUB reading remain unverified.
- No WTR-Lab files or behavior were changed.


### 2026-12-22 — Repair incomplete reader translation call-site update
- Actions run `51106532633` for commit `28a6a5707619d866814b66647103abd5a55d08d3` failed at `:app:compileDebugKotlin` with `ReadActivityViewModel.kt:1319: No value passed for parameter 'chapterIndex'`. The independent live AliceSW API/reader smoke job passed; no APK was produced.
- Root cause: the AI reader translation function was changed to require the actual chapter index and the normal chapter-load call was updated, but the second call in `reloadMLForAllChapters()` was missed.
- Fixed the cache-retranslation call to pass `entry.key`, the chapter index that identifies that cached chapter. Confirmed the source has exactly two calls to the private reader `translate(...)` function and both supply the chapter index.
- This was a build-blocking oversight from the previous patch. Do not mark the audit or release build complete until the replacement workflow passes unit tests, Android lint, debug APK assembly, and artifact upload.
- WTR-Lab remains untouched.


### 2026-12-22 — Fix backup-restore error formatting placeholder
- Full diff review found that the earlier resource-placeholder edit changed `restore_failed_format` to `%2$s` in the default resources even though `SettingScreen` supplies exactly one argument (`error.toString()`). This would throw a formatting exception while reporting a restore failure, masking the original backup error.
- Corrected the placeholder to `%1$s`. Verified the Turkish resource uses the same one-argument format and corrected it too.
- This is a confirmed user-visible error-path defect. Re-run JVM tests, Android Lint, and debug APK build after the fix; no installable artifact is valid until the replacement workflow passes.


### 2026-12-22 — Fix initial reader prefetch window and remaining locale/back lint findings
- Source audit found the initial reader window used `initPaddingTop = 1`. At the first chapter, the requested range therefore included only chapters 1–2, not the required first three chapters. The normal scrolling window already used two chapters ahead.
- Replaced the initial range with a shared `ReaderPrefetchPolicy`: initial loading includes the current chapter plus the next two, normal scrolling retains its configured before/after window, and all ranges clamp their lower bound to chapter zero. Added focused tests for the first-three-chapter window and the chapter-2-to-chapter-4 prefetch requirement.
- Removed the redundant `KEYCODE_BACK` branch from `ReadActivity2.onKeyDown`; back navigation is already handled by `OnBackPressedDispatcher`. This avoids the remaining predictive-back lint error without changing volume-key handling.
- Replaced the three remaining default-locale-sensitive ETA format calls in `BookDownloader2` with `Locale.US`.
- The current CI-generated Lint baseline must be regenerated against this corrected source, reviewed, and committed. The workflow must then stop generating a new baseline on every run.
- WTR-Lab provider-specific code remains untouched.


### 2026-12-22 — Tighten untranslated-fragment checks and make Lint baseline durable
- The source-language detector previously ignored CJK runs shorter than five characters. This could accept short Chinese particles and phrases such as `的`, `但是`, or `你好` as completed English output. Reduced the general run threshold to three, added common short Chinese fragment/particle checks, and retained the intentional two-character proper-name exception covered by tests. Japanese/Korean source checks use a two-character threshold; Japanese kana in an unrelated Chinese-source sample is not misclassified as Han text.
- Updated the English translation prompt to explicitly translate short fragments and romanize Chinese names into Latin letters.
- AI EPUB checkpoint validation now checks both chapter title and body for untranslated source-script text. New saves reject invalid title/body content, old invalid checkpoints are ignored during resume and download-state restoration, and EPUB finalization includes only validated checkpoints. This prevents a legacy bad checkpoint from silently reappearing in a partial or resumed EPUB.
- The reviewed Lint output for commit `45ece72a67a043f5f48507f05613380e31c093a4` contained 114 `MissingTranslation` errors (existing Russian/Spanish/Turkish translation debt) and 565 warnings. The committed baseline contains only those 114 known missing-translation entries; all warnings remain visible in the uploaded Lint report. The baseline intentionally excludes the resolved `NewApi`, `MissingPermission`, `GestureBackNavigation`, and `DefaultLocale` findings.
- Removed the per-build `updateLintBaseline` and baseline-upload steps. CI now runs Lint against the committed, reviewed `app/lint-baseline.xml`; new findings cannot be silently absorbed by regenerating the baseline.
- The three BouncyCastle `TrustAllX509TrustManager` findings remain visible as dependency warnings; no permissive trust manager is implemented in QuickNovel's own network code. WTR-Lab source remains unchanged.


### 2026-12-22 — Pre-push syntax and locale-overlap review
- Pre-push review found that an initial string replacement had left doubled backslashes in the checkpoint validator and test fixtures. Verified the actual source characters, then corrected them so the validator searches for a newline and fixtures contain real chapter separators. This was caught before the branch was pushed or a workflow was started.
- Kept the Chinese short-fragment check from misclassifying an unrelated Japanese sentence containing Kana when the declared source language is Chinese.
- These were caught and corrected before the commit was pushed or a workflow was started; no CI run was affected.


### 2026-12-22 — Prevent stale EPUB fallback when every checkpoint is invalid
- Tightened AI download restoration: an existing EPUB is used as the legacy EPUB-only fallback only when no AI chapter checkpoint files exist. If checkpoint files exist but all fail the new translation-integrity validator, QuickNovel no longer marks the stale EPUB as a valid downloaded novel.
- The checkpoint validator and regression fixtures now use actual newline delimiters; verified the source contains one backslash escape in Kotlin rather than a literal backslash-plus-n sequence.


### 2026-12-22 — Restrict stale-EPUB fallback to well-formed checkpoint names
- Centralized AI checkpoint filename validation and used it when deciding whether invalid checkpoint files should suppress the legacy EPUB-only fallback. Malformed files such as `ai_translated_bad.txt` no longer count as valid chapter checkpoint files.
- Added a focused filename-validation regression test.


### 2026-12-31 — AliceSW website-route and catalogue resilience repair; release-gate cleanup
- Re-read the current branch bible and inspected branch HEAD `30b637dbd80f263b4387ca32d75adab990c7ab47` before editing.
- Reviewed the user-uploaded diagnostic export (captured 2026-12-31). It contains AI translation request failures (Gemini 400/429 and transient 503 responses, plus later Cloudflare/translation integrity failures), but it contains no AliceSW catalogue operation or catalogue stack trace. Those AI failures are not presented as the cause of the catalogue outage.
- Verified current AliceSW public routing has moved to `/books/{book_no}`; the old `/novel/{id}.html` route is retired. The current API distinguishes the public book number from the internal API book ID through `/api/v1/books/by-no/{book_no}`.
- Identified a catalogue resilience defect: catalogue cards were dropped entirely when metadata translation failed, because the card builder required a translated title. Catalogue loading also invoked the slower offline translation fallback, potentially delaying the catalogue while an on-device model initializes. The repair uses bounded online-only metadata translation for catalogue cards and preserves the original title if translation is unavailable.
- Added support for current and wrapped catalogue response shapes, nested book result records, separate public book numbers/internal API IDs, and current `/books/{book_no}` public links. Added safe catalogue request/parse diagnostics without logging tokens or credentials.
- Expanded the live AliceSW smoke test to validate book-number lookup and the current public book route. Added unit coverage for wrapped catalogue payloads, nested search records, translation-unavailable title fallback, and current public URLs.
- Fixed the two Compose Lint findings in AI settings by using Compose `stringResource` instead of querying resources through `LocalContext.current`.
- Previous verification baseline: run `51118266333` passed JVM unit tests and the then-current live AliceSW smoke test, but failed Android Lint (2 errors, 561 warnings, 2 hints; 114 existing MissingTranslation entries filtered by the reviewed baseline). APK assembly was skipped; no installable artifact was produced.
- Current code, tests, smoke checks, and this bible update are being committed together. A fresh workflow must pass unit tests, Lint, debug APK assembly/upload, and the expanded live AliceSW smoke suite before any APK is described as installable.
- WTR-Lab source and behavior remain untouched.


### 2026-12-31 — Correct compile regression and single-chunk AI response recovery
- Follow-up run `53024053923` confirmed the live AliceSW API/reader smoke suite passed, but the build job failed before tests ran: `AliceSWProvider.kt:280` attempted to assign to a local `val synopsis` because it shadowed the `SearchResponse.synopsis` property inside the builder. Android Lint and APK assembly were correctly skipped. Renamed the local value to `bookSynopsis`; no behavior change beyond resolving the shadowing.
- Re-reviewed the uploaded logcat and traced five `IllegalStateException` translation failures to a single-item batch whose only returned translation had an unexpected chunk ID. Because exactly one chunk was requested and exactly one translation was returned, positional recovery is unambiguous. Moved batch parsing into the pure `AiTranslationResponseParser` and now remap that sole item to the sole requested ID; multi-item batches still reject missing, duplicate, or mismatched IDs.
- Added regression tests proving single-item recovery and preserving strict ID validation for multi-item responses.
- The same logcat also records repeated authentication/quota failures and transient 400/429/503/network errors. These are separate from catalogue loading; do not mark them fixed without testing the user's actual credentials and provider responses. The log contains no AliceSW catalogue operation or `AliceSWProvider` diagnostics.
- New source, parser, regression tests, and this bible entry are committed together. Fresh JVM tests, Android Lint, debug APK assembly/upload, and live AliceSW smoke verification are required before an installable build is offered.
- WTR-Lab remains untouched.


### 2026-12-31 — Lint report security audit and Bouncy Castle dependency update
- Successful verification run `53025089724` built commit `eb986d39f8375629186e32d655514791d0f21724`: JVM unit tests passed, Android Lint passed, debug APK assembly and artifact upload passed, and the expanded AliceSW live smoke suite passed.
- Downloaded and inspected the actual Lint HTML report rather than relying only on the summary. It reports 561 warnings, 2 hints, and 114 existing errors filtered by `lint-baseline.xml`; the baseline entries are all existing `MissingTranslation` issues. These warnings remain visible technical debt, not a clean/zero-warning audit.
- Security review traced all three `TrustAllX509TrustManager` findings to the transitive `org.bouncycastle:bcpkix-jdk15to18:1.72` jar brought in by `com.tom-roush:pdfbox-android:2.0.27.0`. The PDFBox POM declares Bouncy Castle `bcprov`, `bcpkix`, and `bcutil` at 1.72. Public Maven security metadata reports multiple vulnerabilities in that old dependency set, with fixes in newer Bouncy Castle releases.
- Updated all three Java 8-compatible Bouncy Castle artifacts together to 1.87 using direct Gradle dependencies so PDFBox resolves a consistent patched set. This is a security maintenance change; it must pass the full JVM test, Lint, and APK build before release.
- Remaining Lint debt to address in later, isolated changes: 236 unused resources, 80 density-independent drawable icons, 40 intent-filter data-tag warnings, 39 KTX suggestions, 31 version-catalog suggestions, 28 hardcoded TextView strings, 13 missing image content descriptions, and 3 left/right RTL attributes. Do not bulk-apply automated fixes without checking behavior and resources.
- The APK from run `53025089724` was independently extracted from the GitHub artifact ZIP and the ZIP passed integrity validation. Its extracted APK SHA-256 was `1ffc2e39f378da98cd04d01c68b7a6d0fc576715edc5590dc17117902e9295d6`; this artifact is a verified intermediate build and is superseded by the Bouncy Castle security update until that update's build passes.
- Device installation and on-device functional acceptance remain pending; CI/live API checks do not replace user-device testing.


### 2026-12-31 — Final release-gate result after security dependency update
- Final source commit: `7e64cc5033e2f74a65986eb07a5730422646f3a3`.
- Run `53026660756` completed successfully: both live-api-smoke and build jobs succeeded. JVM unit tests passed; Android Lint passed; debug APK assembly and upload passed.
- Final artifact ID `18355860985`; extracted APK size 97,384,080 bytes; SHA-256 `a0b21313846fae6187c3f28cf245e577e4346e1671ed7c19ef0358b494d7cdf8`. ZIP and APK integrity checks passed.
- Latest Lint report: 562 warnings, 2 hints, 114 existing MissingTranslation baseline entries filtered, no new errors. One dependency TrustAllX509TrustManager issue remains associated with Bouncy Castle 1.87; keep it visible and investigate reachability rather than suppressing it.
- AI EPUB worker source review confirms cooperative Pause/Resume/Stop controls, checkpoint reuse, and finalization of all valid saved chapters; real-device pause/stop/restart acceptance is still pending.
- No WTR-Lab files were changed.