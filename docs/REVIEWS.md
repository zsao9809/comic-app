# Independent review log

The project requirement is that verification cannot be self-certified by the author. Reviews below were performed by fresh-context agents against the repository; this file records the resulting fixes so a future reviewer can audit the loop.

## Round 1 — 2026-12-10

| Reviewer role | Scope | Key findings | Resolution |
| --- | --- | --- | --- |
| Product/UX research | Reference apps, IA, reader interactions, visual direction | Validated paper/ink direction; pushed for real reader controls, offline state, reader-specific palette, accessibility and less decorative settings | Reader controls + seek, offline banners, fixed reader palette, contrast, semantics, direction onboarding, copy truth pass |
| Source engineering | MangaDex API and legal sources | Safe-only default, zh + zh-hk, external chapter handling, at-home URLs, attribution; advised against pirate aggregators | Applied to source mapping, query parameters, legal copy and source screen |
| Build/QA engineering | Gradle/Compose/Actions, screenshots | Artifact-path mismatch, reader-settings race, weak screenshot assertions, storage retention | APK staging, screenshots run after failing tests, PNG validation, 1-day retention, cleanup workflow |
| Code audit (fresh context) | All production modules | Reader chapter-switch race, retry no-op, download retry/pause state, history deletion semantics, image fit, dead deep link, offline absence, source filtering, dead settings | Added request token + force retry, Cancellation-safe download state, retry/backoff + image validation, history no longer destroys progress, offline monitor, source blocklist, settings cleanup |
| UX/accessibility audit (fresh context) | All screens | Paper palette became dark under dark theme; no page controls; no seek; `inkFaint` contrast 2.58:1; selected state missing; fixed heights; duplicate Wi-Fi switch semantics | Absolute ReaderPalette; working page buttons/slider; darker ink tokens; `selectable`/`toggleable`; flexible heights; switch semantics |
| Test audit (fresh context) | Tests and CI | Stale copy assertion, artifact paths, UI tests passing on loading screens, shared state, demo tag filter ignored, path checks | Fixed assertion, staged APKs, waits for content and enabled state, DemoSource tag filtering, download path/integrity tests |

## What still needs live evidence

- Real emulator boot, Compose test execution and screenshot capture (in progress; screenshots are uploaded as Actions artifacts).
- TalkBack manual pass on reader page actions and onboarding transitions.
- Actual MangaDex network smoke test with a rate-limited, real Chinese chapter; automated tests use fixtures and do not contact third-party content.
- Long-running download beyond WorkManager's non-foreground execution window; current implementation retries transient failures but is not a foreground service.
