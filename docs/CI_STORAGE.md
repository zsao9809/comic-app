# Actions storage budget

Target: stay below 0.5 GB of GitHub Actions artifact/cache storage.

- All uploads use `retention-days: 1`; screenshots and test evidence are also 1 day.
- Gradle caching is intentionally disabled (`cache-disabled: true`), so multi-GB Gradle caches are not retained.
- Per successful `verify`: debug APK (~23 MB), androidTest APK (additional), schemas and reports.
- Per QA: a compressed screenshot artifact (~4–5 MB) plus failure logs only when tests fail.
- `.github/workflows/cleanup.yml` has **no scheduled trigger**; artifacts expire automatically after 1 day. It remains available via manual `workflow_dispatch` (`Storage cleanup`) to delete stale artifacts/caches older than 24h on demand.
- Artifact uploads use `continue-on-error`; a full quota no longer fails `verify`. QA and release build their own APKs instead of downloading artifacts, and release assets live outside Actions artifact storage.
- If the quota is hit, deleting artifacts is not reflected immediately: GitHub recalculates Actions storage every 6–12 hours.
- Note that this repository's cleanup only covers `comic-app`; the separate private `comic-app-desktop` repository keeps its own caches/artifacts (Gradle cache is NOT disabled there) and must be cleaned via its own Settings → Actions or a separate manual process.

The cap is an operational target, not a technical guarantee: GitHub storage accounting includes artifacts and caches from all workflows in the repository. Re-check the Actions storage page before a release burst.

- The repository was made public on 2026-12-23: standard GitHub-hosted runner compute is free and does not consume the private-repo included compute usage, but Actions artifacts still share the account-level 500 MB artifact/Packages allowance; keep the 1-day retention and avoid uploading large artifacts.
