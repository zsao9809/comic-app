# Actions storage budget

Target: stay below 0.5 GB of GitHub Actions artifact/cache storage.

- All uploads use `retention-days: 1`; screenshots and test evidence are also 1 day.
- Gradle caching is intentionally disabled (`cache-disabled: true`), so multi-GB Gradle caches are not retained.
- Per successful `verify`: debug APK (~23 MB), androidTest APK (additional), schemas and reports.
- Per QA: a compressed screenshot artifact (~4–5 MB) plus failure logs only when tests fail.
- `.github/workflows/cleanup.yml` runs every 6 hours and deletes artifacts/caches older than 24h.
- Artifact uploads use `continue-on-error`; a full quota no longer fails `verify`. QA and release build their own APKs instead of downloading artifacts, and release assets live outside Actions artifact storage.
- If the quota is hit, deleting artifacts is not reflected immediately: GitHub recalculates Actions storage every 6–12 hours.
- For a burst of many `[shots]` runs, manually run **Storage cleanup** and check totals in the workflow log.

The cap is an operational target, not a technical guarantee: GitHub storage accounting includes artifacts and caches from all workflows in the repository. Re-check the Actions storage page before a release burst.
