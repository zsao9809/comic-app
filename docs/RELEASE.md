# Release process

## Current status

The repository produces a **technical preview signed with a committed, non-production PKCS12 key**, not a store-ready build.

- `versionCode` = GitHub Actions run number, `versionName = 1.0.0-preview.<run>` (`app/build.gradle.kts`)
- CI stages `app-debug.apk`, `app-debug-androidTest.apk`, test reports and the Room schema
- A manual `workflow_dispatch` or `[release]` push on `main` rebuilds the APK and publishes `v1.0.0-preview` after `verify` passes; `android-qa` runs on `[shots]`/dispatch
- The release asset is `baimiao-1.0.0-preview.apk` plus `SHA256SUMS.txt`

## What production would require

1. A stable release keystore stored only in GitHub Actions secrets, never in the repo or artifacts. Generate the APK/AAB with `assembleRelease`/`bundleRelease`, enable minification/resource shrinking, and verify with `apksigner verify`.
2. Versioning driven by a tag or explicit release input; use `versionCode` increments and immutable release assets.
3. A privacy policy URL, terms, data-safety declaration, content rating, store listing, screenshots, support URL and a rights/takedown contact.
4. A distribution decision for mainland China (ICP/备案, 软著, privacy/SDK inventory, minor-protection review, licensed content) and for Google Play (target-API deadline, signed AAB, store policy review).
5. QA on API 26/35/36, rotation/process death, talkback, font scale, slow networks and a long download.
6. Action pinning/provenance/SBOM and an incident-response runbook.

None of these are claimed as complete by this technical preview.
