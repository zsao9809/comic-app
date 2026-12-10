# Contributing

Thank you for improving Baimiao.

## Ground rules

- Do not add scrapers for unauthorized manga aggregators, login bypasses, paywall circumvention or adult-content sources.
- A new source must implement `ComicSource` and come with a legal provenance note.
- Do not add analytics, ad SDKs or account/telemetry code.
- Never commit keys, keystores, APKs or build outputs.
- All builds are validated in GitHub Actions. Do not add steps that require a local Android SDK.

## Development loop

1. Open a focused issue or describe the user problem in a PR.
2. Add the smallest change; include tests at the right layer.
3. Run the cloud workflow. Unit tests, Lint, debug APK and androidTest APK must pass before merge.
4. For UI changes, trigger the emulator QA job (`workflow_dispatch` or include `[shots]` in the commit message) and review the uploaded screenshots.
5. Update PRODUCT.md / DESIGN.md when you change a user-facing principle, not for small implementation details.

## Design quality bar

- Every new screen needs loading, empty, error and offline behavior.
- Touch targets at least 48 dp; icon-only controls need content descriptions.
- Text scaling must not clip controls; do not fix heights for text containers.
- A screen has one primary action. Avoid decorative cards, gradients and shadows.
- Do not use color alone to convey state.
- Chinese copy is user-facing product: use sentence case, no filler, no exclamation marks.

## Reviews

A change is reviewed by someone (or a fresh-context agent) other than its author. For reader, download, data and CI changes, include a short verification note with commands, screenshots or test evidence.
