# Rights-holder and takedown process

Baimiao has no manga hosting service and stores no server-side catalog. The built-in remote sources are Dongman (default, official free public chapters) and MangaDex (optional, public API). Debug personal preview builds additionally register the unofficial aggregators Manhuashe, Zaimanhua and CopyManga, the adult sources JMComic and E-Hentai (E站), and a fictional demo catalog; none of these debug sources is registered in release builds.

If a work shown through one of these sources and you believe it is unauthorized:

1. Use that source's own report/takedown process first:
   - **Dongman**: use the official Dongman site's report/takedown channel; their moderation controls whether the free public chapter remains reachable.
   - **MangaDex**: use MangaDex's own report/takedown process for the upload; their moderation controls whether the chapter remains reachable through the public API.
   - **Debug-only sources** (Manhuashe, Zaimanhua, CopyManga, JMComic, E-Hentai): use the corresponding original platform's report/takedown channel.
2. If the concern is about Baimiao itself (for example a packaging/branding issue), contact the maintainer through the repository's private security advisory channel or GitHub issues. Include the work title, the URL, and the right you represent. Do not include personal identity documents in a public issue.
3. Baimiao cannot remotely erase a file a user already downloaded to their own device. Users can remove downloaded chapters in Download management.

Debug preview builds register the unofficial JMComic source (the JMComic app's mobile API) and the E-Hentai (E站) source (anonymous public `e-hentai.org` gallery pages; no login, cookies or ExHentai account integration). Both are compiled into debug builds only, never into a release build, exist solely for the author's personal debugging, require an age/content confirmation before selection, and host none of their content. Rights remain with the original site and authors.

There is no promise that third-party content will be removed from any source or from another user's device; the app can only respect the source's availability and cease displaying content on subsequent requests.
