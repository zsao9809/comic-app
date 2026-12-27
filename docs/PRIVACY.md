# Privacy policy · 隐私政策

_Last updated: 2026-12-27._

Baimiao is local-first. It does not create an account, does not include advertising, analytics, crash-reporting or social SDKs, and by default does not upload your library, reading history or search history. The only upload path is the optional WebDAV sync that you configure yourself, described below.

## Data stored on your device

- Library entries, chapter read markers, reading progress and history
- Search history, app preferences, reader settings and the last working endpoint for debug-only sources
- Chapters you explicitly download (image files and metadata)
- Optional WebDAV server address, username and password (the password is encrypted with Android Keystore AES-GCM in app-private storage) and recovery snapshots of the three sync tables (`recovery/latest.json`, `recovery/previous.json`)

This data remains until you clear it in Settings, delete a download, or uninstall the app. System cloud backup is disabled for these files. Downloads live in app-private storage and are not exposed through MediaStore. Remote cover and page images are kept in an app-private Coil image cache of up to 256 MB so returning to a chapter is faster; clear it in Settings at any time.

## Network requests

The default source is Dongman (official free public chapters); MangaDex is an optional public-API source. When you use discovery, search, details, online reading or download:

- Direct HTTPS requests are made to the selected source and its image CDN: Dongman (`m.dongmanmanhua.cn`, `cdn.dongmanmanhua.cn`, `cdn-sns.dongmanmanhua.cn`), MangaDex (`api.mangadex.org`, `uploads.mangadex.org`, `*.mangadex.network`), or — in debug-only personal preview builds — the unofficial aggregators Manhuashe (`www.311s.com`, `311s.com`, `comic.5um.net`, `manhua.5um.net`), Zaimanhua (`v4api.zaimanhua.com`, `v3api.zaimanhua.com`, `images.zaimanhua.com`, `i.zaimanhua.com`), CopyManga (`api.copy202601.com`, `api.copy202602.com`, `api.copy4000.com`, `api.manga2026.xyz`, `api.mangacopy.com`, `www.copy4000.com`, `www.mangacopy.com`, `www.copy202601.com`, `www.copy202602.com`, `*.mangafunb.fun`), JMComic (the official JMComic app's mobile API and rotating image CDNs, including its domain-server text files that publish the current API / image hosts), and E站 / E-Hentai (`e-hentai.org` public gallery pages, `ehgt.org`, `*.hath.network` and other image hosts returned by the viewer pages; `exhentai.org` is listed only as a speed-test probe candidate and requires login cookies, so the anonymous source does not log in or use ExHentai content). Debug builds also include an offline fictional demo catalog that makes no network requests.
- Requests include your IP address, a User-Agent (the app UA, or a desktop browser UA where a source requires it), the requested gallery/chapter identifiers, and — when you search — the search text. Each source processes these requests under its own terms and privacy policy.
- Only when you explicitly test the connection or run WebDAV sync/upload/download actions, direct HTTPS requests are sent to the WebDAV server you entered, using Basic Auth with the saved username and password. The sync file contains only bookshelf entries, reading history, chapter progress and sync metadata (format, version, source, timestamp). Search history, app preferences, content-source selection, adult confirmation, downloads, image cache and WebDAV credentials are not included.
- Baimiao has no proxy or hosted sync server and does not receive a copy of those requests. Your chosen WebDAV server processes them under its own terms and privacy policy.

## Permissions

`INTERNET` is required to load content and to use optional WebDAV sync. `ACCESS_NETWORK_STATE` is used for offline status and download network constraints. Baimiao does not request storage, contacts, location, camera, microphone or notification permissions in this build.

## Children and content

MangaDex requests use its `safe` content rating only; Dongman only exposes free public chapters. Debug preview builds additionally register the unofficial JMComic source and the E站 (E-Hentai) source: both serve adult galleries marked as pornographic. E-Hentai anonymously reads public `e-hentai.org` pages without logging in, storing cookies or using ExHentai account content. For both sources the app requires an explicit age/content confirmation the first time the source is selected, and the external website link and speed-test entry are hidden until that confirmation is given. Neither source is registered in release builds. The app is not directed at children under 13. No identity-based age verification, parental control or real-name system is included in this preview.

## Your choices

- Clear image cache, search history, and reading history/progress in Settings (clearing search or reading history asks for confirmation).
- WebDAV sync is opt-in: only actions you explicitly start (testing the connection, starting sync / upload / download) contact your server. Overwrite import and clearing local sync data stay on-device. Credentials remain on this device; saving a new configuration replaces the saved one, and clearing app data or uninstalling removes saved credentials and recovery snapshots. Removing the remote sync file is done in your WebDAV service.
- Delete individual downloads or download groups in Download management.
- Uninstall the app to remove all local data.

## Copyright and takedown

Baimiao does not host manga. If you are a rights holder, follow [the takedown guidance](TAKEDOWN.md). Contact the maintainers through the repository's private security advisory or issue channel for app-specific concerns. Do not post personal data or copyrighted pages in a public issue.

## Changes

This policy may be updated with the app; the version in the repository is the current policy for the corresponding build.
