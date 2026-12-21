# QuickNovel — AI Agent Instructions

> This file is the project handover and operating contract for any AI or developer working in this repository. Read it before inspecting, changing, testing, or building code. Keep it current in the same commit as related code changes.

## 1. Non-negotiable working rules

1. **Fix defects, do not merely report them.** If you discover a bug, regression, omission, unsafe assumption, or meaningful UX problem in code you wrote or are responsible for, investigate it and fix it in the same work session. Do not stop at an audit report.
2. **Understand the existing app before editing.** Trace the relevant data flow, storage model, navigation, download lifecycle, reader behavior, and existing conventions. Reuse established app functionality instead of creating parallel implementations without a clear reason.
3. **Preserve working features.** Do not modify unrelated systems. In particular, do not touch WTR-Lab login/embedded browser/catalogue/AI chapter integration, the native downloader, or working AliceSW provider/catalogue/chapter fetching unless the user explicitly asks or a verified dependency requires it. If a change could affect one of these, inspect and test the impact first.
4. **No regressions to existing translators.** AI translation work must preserve the existing translation framework and provider implementations unless explicitly authorized.
5. **Chinese-to-English is a critical use case.** Preserve chapter order, all paragraphs, punctuation, formatting where practical, and complete translation coverage. Never silently accept partially translated chapters.
6. **Keep native Chinese downloads and AI-translated downloads separate.** AliceSW's native downloader already saves the original Chinese novel. The added AI exporter/downloader is only for AliceSW novels translated by the app. It must not replace, intercept, or alter native Chinese downloads.
7. **AI EPUBs are first-class downloaded novels.** Save them through QuickNovel's existing downloaded-novels/library mechanisms so they appear in the Downloads page and can be opened by the normal reader. Mark AI-translated downloads with a visible `AI` tag beside the title. Do not label ordinary/native downloads as AI.
8. **AI exports are cumulative and resumable (Option A).** Exporting chapters 1–50 and later 51–100 must update/merge the same AI novel so the resulting EPUB contains chapters 1–100 in source order. Re-exporting overlapping ranges should reuse valid saved translations and fill missing chapters. Do not create duplicate novel entries or treat a later range as a separate book.
9. **Preserve source chapter identity.** Partial/non-contiguous exports must retain original AliceSW chapter indexes and the full source chapter count. Distinguish source indexes from the number of EPUB sections actually present. Restore this correctly after process death/restart; do not mark chapters as downloaded merely because a higher index exists.
10. **Stable identities and safe background work.** Avoid collision-prone identifiers for book/work identity. Background exports must be resumable, cancellation-aware, report accurate progress, and handle duplicate requests explicitly rather than silently ignoring them.
11. **UX matters.** Test small screens, scrolling, keyboard/IME behavior, accessibility labels, loading/empty/error states, cancellation, retry, and returning to an active background export. Progress must reflect the actual worker stage.
12. **Audit before building.** Review the diff and relevant call sites; look for compile errors, lifecycle problems, stale state, race conditions, incorrect metadata, resource leaks, performance/lag, and edge cases. Add focused tests for logic that can be unit-tested.
13. **Run verification.** Run relevant unit tests and the configured build/workflows. Check the actual result and artifact. A successful commit or queued workflow is not a successful build.
14. **Be exact about status.** Never claim code was pushed, tests passed, a build succeeded, or an APK exists unless verified from GitHub/tool output. Clearly separate implemented, tested, pending, and unverified work. Do not invent download links or artifact paths.
15. **Batch related work.** Avoid triggering repeated builds for tiny changes when a coherent batch can be reviewed and tested together. Do not start a build before the user-approved implementation is ready unless the user explicitly requests an immediate build.
16. **No unrelated scope creep.** Do only the requested work and necessary fixes. Ask one focused question if a decision materially affects architecture or user-visible behavior and cannot be safely inferred.
17. **Update this file every time code changes.** Any commit that adds, modifies, or deletes application code, tests, build configuration, or project behavior must also update this file's **Change log** in the same commit. Record the changed areas, behavior, tests run and exact outcome, workflow/build status, and known limitations. If no code changes are made, do not create a fake change-log entry.
18. **Start every new work session here.** Read this file from the current target branch, verify the current branch/HEAD and working tree, then inspect the latest commits and relevant code. Do not rely on an old chat summary when repository state can be checked directly.

## 2. QuickNovel project boundaries and expected behavior

### AliceSW native downloads
- AliceSW is a Chinese-language source.
- The existing native downloader downloads the original Chinese novel.
- Keep this path intact and independent from AI EPUB export.

### AliceSW AI-translated EPUB downloads
- The app translates AliceSW chapter content and saves successful translations as an EPUB in the existing downloaded-novels system.
- AI EPUB entries must have a visible `AI` marker beside their title in the Downloads page/list and grid.
- Multiple exported ranges for the same AliceSW novel must merge into one cumulative EPUB, preserving original chapter order and source indexes.
- Previously translated valid chapters should be reused; do not translate them again unnecessarily.
- Missing chapters should be translated and added. Incomplete/invalid checkpoints must not be treated as successful translations.
- Do not let AI EPUB metadata corrupt native downloader state or vice versa.

### Other protected systems
- WTR-Lab sign-in, embedded browser/session, catalogue, and AI chapter support are established working features; leave them alone unless explicitly requested.
- Do not casually rewrite the AliceSW catalogue, search, login, or chapter-fetching code while working on EPUB export.
- Preserve the existing translation providers/framework and normal reader behavior.

## 3. Required workflow for every task

1. Read this file and inspect the current branch/HEAD.
2. Trace the relevant app flow end-to-end before coding.
3. Identify risks and define the smallest safe change set.
4. Implement the requested work and fix defects discovered during the investigation.
5. Add/update tests for parsing, range math, metadata, persistence, merging, and state restoration as applicable.
6. Review the full diff, including this file's updated change log.
7. Run tests/build and inspect workflow jobs/artifacts. If something fails, diagnose and fix it; do not hide or work around a real failure.
8. Update the change log with exact results.
9. Report the commit, changed behavior, tests/build status, and remaining limitations. Never call pending checks complete.

## 4. Change log

### 2026-12-21 — AI EPUB cumulative download and identity work
- Added cumulative AI EPUB handling so later chapter ranges are intended to merge with existing saved chapter checkpoints for the same AliceSW novel.
- Updated download-state restoration to read original zero-based chapter indexes from AI checkpoint filenames rather than assuming saved chapters form a continuous range starting at zero.
- Separated source chapter count from actual EPUB section count in AI EPUB metadata, including the full source chapter count when the user exports only a partial range.
- Updated the reader's AI EPUB cache validation to use the EPUB section count rather than the highest source chapter index.
- Added an AI title marker to the Downloads list and grid for the dedicated AI import source.
- Restricted the reader-side AI EPUB save path to AliceSW novels.
- Added a unit test for restoration of non-contiguous source chapter indexes.
- Replaced URL `String.hashCode()` use for AliceSW export work identity and fallback translation identity with a truncated SHA-256 digest.
- Commits in this work batch: `4202c214faa742c14177ea9067ec7c3d9e7fcbe4`, `21995d0d69066320666de3fe5d50a2e3b1cf5dac`, `21b692876ee8a74689bf8dcec70b8b9e039b65cc`, `15d69e465517dc0cc01e3609b8451532c7dc932c`.
- Verification at time of writing: GitHub Actions run `50781170596` was still running; build, unit tests, live AliceSW smoke test, and APK artifact were **not yet confirmed**. Check the workflow before relying on this code.
- Runtime verification on a physical Android device/emulator has not been performed in this work batch.
