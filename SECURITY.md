# Security & privacy

## Reporting

Please report security issues privately via GitHub Security Advisories for this repository. Do not open a public issue for a vulnerability affecting users. For privacy, licensing or rights-holder requests, use the repository's private maintainer channel described in [docs/PRIVACY.md](docs/PRIVACY.md) and [docs/TAKEDOWN.md](docs/TAKEDOWN.md).

## Scope

- The app stores no account data. Library, history, progress, preferences and downloads are local to the device.
- Backups are disabled (`allowBackup=false`); data extraction rules exclude the database, preferences and files.
- Cleartext HTTP is disabled; only system trust anchors are accepted.
- No analytics, advertising or crash-reporting SDK is included.
- Network requests go to the configured content source (Dongman by default, optional MangaDex; debug-only personal sources) and its image CDN. Optional user-configured WebDAV sync sends only the three sync tables over HTTPS to the user's own server when explicitly triggered.

## Hardening notes

- Untrusted content from a source is mapped into domain models before UI use; provider DTOs never reach Compose.
- Download paths are app-private and canonical-path checked; file names are generated, not taken from URLs.
- Downloaded pages are validated as real image payloads and capped at 40 MB each.
- CI does not persist checkout credentials and does not print secrets.
