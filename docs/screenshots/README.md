# Visual QA evidence

Captured by `.github/workflows/android.yml` on an API 30 / Pixel 5 / 1080×2340 emulator using `scripts/capture-screenshots.sh`. The five Compose journey tests passed in the same run (`OK (5 tests)`), then the app data was cleared and the demo seeder was launched with `--ez demo true`.

| File | State |
| --- | --- |
| 01-onboarding-welcome.png | First run, welcome |
| 02-onboarding-setup.png | First run, reading setup |
| 03-home-light.png | Home, light, demo library |
| 04-explore-light.png | Discover / popular |
| 05-filter-sheet.png | Filter sheet |
| 06-search-results.png | Tag filter results |
| 07-library-light.png | Library |
| 08-details-light.png | Work details, resume point |
| 09-reader-light.png | Reader page 2 / 4, chrome visible |
| 10-reader-settings.png | Reader settings sheet |
| 11-profile-light.png | Profile and stats |
| 12-settings-light.png | Settings |
| 12b-privacy.png | Privacy and licenses |
| 13-history-light.png | Reading history |
| 14-downloads-light.png | Empty download manager |
| 15-home-dark.png | Home, dark |
| 16-details-dark.png | Details, dark |
| 17-reader-dark.png | Reader, app dark — intentionally identical to 09 because the reader palette does not follow the app theme |

Screenshots are evidence of layout and navigation, not a pixel-perfect golden suite. The demo source and artwork are debug-only; release builds do not register them.
