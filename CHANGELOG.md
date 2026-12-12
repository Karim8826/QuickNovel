# Patch notes

## Unreleased — AliceSW performance and search update

This update focuses on making the AliceSW provider faster and more reliable while preserving QuickNovel's native download workflow.

### Fixed
- Corrected AliceSW category/tag filter handling.
- Prevented obsolete catalogue requests from blocking newer category selections.
- Changed the novel browser action to open the public AliceSW novel page instead of an API response.
- Added bounded catalogue request waits and a stale-cache fallback so slow requests are less likely to leave the catalogue blank.
- Added a timeout and original-text fallback for catalogue title translation.

### Performance
- Catalogue browsing translates titles only; descriptions and chapter names are not translated as part of the catalogue request.
- Added a short-lived in-memory catalogue cache to reduce repeat network requests.
- Avoided waiting indefinitely for translation before displaying catalogue results.
- Chapter-name translation is deferred until the Chapters tab is opened.

### Search
- Added bilingual English/Chinese search.
- English queries are searched as entered and also translated to Chinese when translation is available.
- Chinese queries are searched directly without an unnecessary translation step.
- Results from both searches are merged and deduplicated.
- Search-query translations are cached; translation failure does not prevent the original query from being searched.

### Preserved
- QuickNovel's native downloader.
- Native EPUB export.
- AliceSW login page in Settings and its authentication flow.
- English catalogue titles.

### Removed
- Removed the optional LinkToEPUB handoff. It is no longer part of the AliceSW result screen.

### Verification status
The changes are committed to the `feature/alicesw-provider` branch. The APK is not considered ready until the Android build and live API checks complete successfully. See the [latest CI build](https://github.com/Karim8826/QuickNovel/actions/workflows/alicesw-build.yml).

