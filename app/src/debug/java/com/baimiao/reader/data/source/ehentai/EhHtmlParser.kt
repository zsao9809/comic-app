package com.baimiao.reader.data.source.ehentai

import com.baimiao.reader.core.model.SourceException
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal data class EhViewerPage(
    val imageUrl: String,
    val reloadKey: String?,
    val width: Int?,
    val height: Int?,
)

internal object EhHtmlParser {
    private val WHITESPACE = Regex("""\s+""")
    private val GALLERY_LINK = Regex("""/g/(\d+)/([0-9A-Za-z]+)""")
    private val JS_GID = Regex("""var\s+gid\s*=\s*(\d+)""")
    private val JS_TOKEN = Regex("""var\s+token\s*=\s*["']([0-9A-Za-z]+)["']""")
    private val POPUP_IDENTITY = Regex("""gallerypopups\.php\?gid=(\d+)(?:&amp;|&)t=([0-9A-Za-z]+)""")
    private val PAGE_COUNT = Regex("""(\d[\d,]*)\s*pages?""", RegexOption.IGNORE_CASE)
    private val GPC_TOTAL = Regex("""of\s+([\d,]+)\s+images?""", RegexOption.IGNORE_CASE)
    private val SHOWING = Regex(
        """Showing\s+([\d,]+)\s*-\s*([\d,]+)\s+of\s+([\d,]+)\s+images?""",
        RegexOption.IGNORE_CASE,
    )
    private val CSS_URL = Regex("""url\(\s*['"]?([^)'"\s]+)""", RegexOption.IGNORE_CASE)
    private val NEXT_URL_VAR = Regex("""var\s+nexturl\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val POSTED_AT = Regex("""(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2})""")
    private val RATING_LABEL = Regex("""Average:\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val RATING_JS = Regex("""average_rating\s*=\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val VIEWER_REF = Regex("""/s/([A-Za-z0-9]+)/(\d+)-(\d+)""")
    private val RELOAD_KEY = Regex("""nl\(\s*['"]([^'"]+)['"]\s*\)""")
    private val XRES_JS = Regex("""var\s+xres\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val YRES_JS = Regex("""var\s+yres\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val STYLE_WIDTH = Regex("""(?:^|;)\s*width\s*:\s*(\d+)(?:px)?""", RegexOption.IGNORE_CASE)
    private val STYLE_HEIGHT = Regex("""(?:^|;)\s*height\s*:\s*(\d+)(?:px)?""", RegexOption.IGNORE_CASE)
    private val BROKEN_IMAGE = Regex(
        """/(?:509s?\.gif|509s?%2egif)(?:$|[?#])""",
        RegexOption.IGNORE_CASE,
    )

    private val GALLERY_NOT_FOUND_PHRASES = listOf(
        "gallery not found",
        "key missing, or incorrect key",
        "has been removed",
        "gallery not available",
        "pining for the fjords",
    )
    private val VIEWER_NOT_FOUND_PHRASES = listOf(
        "page out of range",
        "invalid page",
        "gallery not found",
        "key missing, or incorrect key",
    )
    private val RATE_LIMIT_PHRASES = listOf(
        "you are viewing too many pages",
        "too many pages",
        "opening pages too fast",
        "excessive pageloads",
        "temporarily banned",
        "bandwidth limit exceeded",
        "image viewing limits",
        "viewing limits",
        "exceeded your image",
        "image limit reached",
        "exceeded your quota",
        "quota exceeded",
        "quota has been exceeded",
        "exceeded your gallery quota",
        "viewing quota",
        "gallery quota",
        "quota reached",
        "out of quota",
        "has been banned",
        "searching too fast",
        "search too fast",
        "too many requests",
        "rate limit",
    )

    // ---------------------------------------------------------------------------------------------
    // List
    // ---------------------------------------------------------------------------------------------

    fun parseList(html: String): EhListPage {
        if (html.isBlank()) throw SourceException.Parse()
        val doc = parseDocument(html)
        val nextUrl = parseNextUrl(html, doc)
        val rows = listRows(doc)
        if (rows.isEmpty()) {
            if (isNoHitsPage(doc)) {
                return EhListPage(emptyList(), nextUrl)
            }
            // Some quota/ban pages keep the normal E-Hentai title and page chrome; detect them
            // before treating an empty row list as a valid empty result.
            detectError(doc, html, viewer = false)?.let { throw it }
            if (looksLikeListPage(doc, html)) {
                return EhListPage(emptyList(), nextUrl)
            }
            throw SourceException.Parse()
        }
        val items = LinkedHashMap<String, EhListItem>()
        for (row in rows) {
            val item = parseRow(row) ?: continue
            if (!items.containsKey(item.id)) items[item.id] = item
        }
        if (items.isEmpty()) {
            detectError(doc, html, viewer = false)?.let { throw it }
            throw SourceException.Parse()
        }
        return EhListPage(items.values.toList(), nextUrl)
    }

    fun parseNextUrl(html: String): String? {
        if (html.isBlank()) return null
        return parseNextUrl(html, parseDocument(html))
    }

    private fun parseNextUrl(html: String, doc: Document): String? {
        NEXT_URL_VAR.find(html)?.let { match ->
            val raw = match.groups[1]?.value ?: match.groups[2]?.value ?: ""
            val value = Parser.unescapeEntities(raw, false).trim()
            if (isUsableNextUrl(value)) return value
        }
        val next = doc.selectFirst("#dnext[href]") ?: doc.selectFirst("#unext[href]")
        val href = next?.attr("href")?.trim().orEmpty()
        return href.takeIf(::isUsableNextUrl)
    }

    private fun isUsableNextUrl(value: String): Boolean =
        value.isNotEmpty() &&
            value != "#" &&
            !value.startsWith("javascript:", ignoreCase = true)

    private fun listRows(doc: Document): List<Element> {
        val compact = doc.select("table.itg tr").filter {
            it.selectFirst("td.gl3c a[href*=/g/]") != null
        }
        if (compact.isNotEmpty()) return compact
        val fallback = doc.select("tr").filter {
            it.selectFirst("td.glname a[href*=/g/]") != null
        }
        if (fallback.isNotEmpty()) return fallback
        // Extended layout (`table.itg.glte`): thumbnail/title links live under td.gl1e/gl2e and
        // the title is a div.glink; tags live in .gt[title] anywhere in the row.
        val extended = doc.select("table.itg tr").filter {
            it.selectFirst("div.glink") != null && it.selectFirst("a[href*=/g/]") != null
        }
        if (extended.isNotEmpty()) return extended
        return doc.select("div.gl1t").filter { it.selectFirst("a[href*=/g/]") != null }
    }

    private fun parseRow(row: Element): EhListItem? {
        val anchor = row.selectFirst("td.gl3c a[href*=/g/]")
            ?: row.selectFirst("td.glname a[href*=/g/]")
            ?: row.selectFirst("a[href*=/g/]")
            ?: return null
        val match = GALLERY_LINK.find(anchor.attr("href")) ?: return null
        val gid = match.groupValues[1]
        val token = match.groupValues[2]
        val title = clean(row.selectFirst(".glink")?.text())
            .ifBlank { clean(anchor.text()) }
            .ifBlank { clean(anchor.attr("title")) }
        if (title.isEmpty()) return null
        val img = row.selectFirst("td.gl2c img")
            ?: row.selectFirst(".gl3t img")
            ?: row.selectFirst("img")
        val coverUrl = coverFromImg(img)
        val uploader = clean(
            (row.selectFirst("td.gl4c a[href*=/uploader/]")
                ?: row.selectFirst("a[href*=/uploader/]"))?.text(),
        ).ifBlank { null }
        val pageCount = parseRowPageCount(row)
        val tags = parseRowTags(row)
        val category = clean(
            row.selectFirst("td.gl1c .cn")?.text()
                ?: row.selectFirst("td.gl1c .cs")?.text()
                ?: row.selectFirst(".glcat .cn")?.text()
                ?: row.selectFirst(".glcat .cs")?.text()
                ?: row.selectFirst(".cs")?.text()
                ?: row.selectFirst(".cn")?.text(),
        ).ifBlank { null }
        return EhListItem(
            gid = gid,
            token = token,
            title = title,
            coverUrl = coverUrl,
            uploader = uploader,
            tags = tags,
            pageCount = pageCount,
            category = category,
        )
    }

    private fun parseRowPageCount(row: Element): Int? {
        for (cell in row.select("td.gl4c div")) {
            parsePageCountText(clean(cell.text()))?.let { return it }
        }
        return parsePageCountText(clean(row.text()))
    }

    private fun parseRowTags(row: Element): List<String> {
        val result = LinkedHashSet<String>()
        val titled = row.select(".gt[title]")
        if (titled.isNotEmpty()) {
            for (tag in titled) {
                val value = clean(tag.attr("title")).ifBlank { clean(tag.text()) }
                if (value.isNotEmpty()) result.add(value)
            }
            return result.toList()
        }
        for (tag in row.select(".gt")) {
            val value = clean(tag.text())
            if (value.isNotEmpty()) result.add(value)
        }
        return result.toList()
    }

    private fun isNoHitsPage(doc: Document): Boolean {
        val text = visibleText(doc)
        return text.contains("no hits found") || text.contains("no unfiltered results")
    }

    private fun looksLikeListPage(doc: Document, rawHtml: String): Boolean {
        if (looksLikeGalleryPage(doc)) return false
        if (doc.selectFirst("table.itg, #searchbox, #dnext, #unext, #toppane, .searchnav") != null) {
            return true
        }
        if (rawHtml.contains("var nexturl", ignoreCase = true)) return true
        return doc.title().contains("E-Hentai Galleries", ignoreCase = true)
    }

    // ---------------------------------------------------------------------------------------------
    // Gallery
    // ---------------------------------------------------------------------------------------------

    fun parseGallery(html: String): EhGallery {
        if (html.isBlank()) throw SourceException.Parse()
        val doc = parseDocument(html)
        var title = clean(doc.selectFirst("#gn")?.text())
            .ifBlank { clean(doc.selectFirst("#gj")?.text()) }
        if (title.isEmpty()) {
            detectError(doc, html, viewer = false)?.let { throw it }
            title = doc.select("h1")
                .map { clean(it.text()) }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
        }
        if (title.isEmpty()) throw SourceException.Parse()

        val japaneseTitle = clean(doc.selectFirst("#gj")?.text()).ifBlank { null }
        val pageCount = parseGalleryPageCount(doc) ?: throw SourceException.Parse()
        val refs = extractRefs(doc, expectedGid = null)
        val fallbackGid = refs.firstOrNull()?.gid
        val identity = extractGalleryIdentity(doc, html, fallbackGid)
            ?: throw SourceException.Parse()
        val (gid, token) = identity
        val firstBatch = extractRefs(doc, expectedGid = gid)
        if (firstBatch.isEmpty()) throw SourceException.Parse()

        val coverUrl = parseGalleryCover(doc)
        val category = clean(
            doc.selectFirst("#gdc .cn")?.text()
                ?: doc.selectFirst("#gdc .cs")?.text()
                ?: doc.selectFirst("#gdc")?.text(),
        ).ifBlank { null }
        val uploader = clean(doc.selectFirst("#gdn a[href*=/uploader/]")?.text()).ifBlank { null }
        val tags = parseGalleryTags(doc)
        return EhGallery(
            gid = gid,
            token = token,
            title = title,
            japaneseTitle = japaneseTitle,
            coverUrl = coverUrl,
            category = category,
            uploader = uploader,
            pageCount = pageCount,
            postedAt = parsePostedAt(doc),
            rating = parseRating(doc, html),
            tags = tags,
            languageCode = parseLanguageCode(tags),
            firstBatch = firstBatch,
        )
    }

    fun parseGalleryBatch(html: String): EhGalleryBatch {
        if (html.isBlank()) throw SourceException.Parse()
        val doc = parseDocument(html)
        val refs = extractRefs(doc, expectedGid = null)
        val showingText = clean(doc.selectFirst("p.gpc")?.text())
        val showing = SHOWING.find(showingText)
        val showingStart = showing?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
        val showingEnd = showing?.groupValues?.get(2)?.replace(",", "")?.toIntOrNull()
        val totalFromGpc = showing?.groupValues?.get(3)?.replace(",", "")?.toIntOrNull()
        val totalPages = totalFromGpc ?: parseLengthPages(doc)
        if (refs.isEmpty()) {
            if (!looksLikeGalleryPage(doc)) {
                detectError(doc, html, viewer = false)?.let { throw it }
                throw SourceException.Parse()
            }
        }
        return EhGalleryBatch(
            refs = refs,
            totalPages = totalPages,
            showingStart = showingStart,
            showingEnd = showingEnd,
        )
    }

    private fun extractGalleryIdentity(
        doc: Document,
        html: String,
        fallbackGid: String?,
    ): Pair<String, String>? {
        var gid = JS_GID.find(html)?.groupValues?.get(1)
        var token = JS_TOKEN.find(html)?.groupValues?.get(1)
        val canonical = GALLERY_LINK.find(
            doc.selectFirst("link[rel=canonical][href]")?.attr("href").orEmpty(),
        )
        if (gid == null) gid = canonical?.groupValues?.get(1)
        if (token == null) token = canonical?.groupValues?.get(2)
        val popup = POPUP_IDENTITY.find(html)
        if (gid == null) gid = popup?.groupValues?.get(1)
        if (token == null) token = popup?.groupValues?.get(2)
        if (gid == null) gid = fallbackGid
        if (token == null) {
            token = doc.select("[href*=/g/]").asSequence()
                .mapNotNull { GALLERY_LINK.find(it.attr("href")) }
                .firstOrNull { gid == null || it.groupValues[1] == gid }
                ?.groupValues?.get(2)
        }
        if (gid == null) return null
        // Real pages always expose the gallery token; minimal documents may only carry refs.
        return gid to (token ?: "")
    }

    private fun parseGalleryPageCount(doc: Document): Int? {
        parseLengthPages(doc)?.let { return it }
        val gpc = clean(doc.selectFirst("p.gpc")?.text())
        val match = GPC_TOTAL.find(gpc) ?: return null
        val total = match.groupValues[1].replace(",", "").toIntOrNull() ?: return null
        return total.takeIf { it > 0 }
    }

    private fun parseLengthPages(doc: Document): Int? {
        val value = gddValue(doc, "Length") ?: return null
        return parsePageCountText(value)
    }

    private fun parsePageCountText(text: String): Int? {
        val match = PAGE_COUNT.find(text) ?: return null
        val count = match.groupValues[1].replace(",", "").toIntOrNull() ?: return null
        return count.takeIf { it > 0 }
    }

    private fun gddValue(doc: Document, label: String): String? {
        for (row in doc.select("#gdd tr")) {
            val cells = row.select("td, th")
            if (cells.size < 2) continue
            val key = clean(cells[0].text()).trimEnd(':').trim()
            if (key.equals(label, ignoreCase = true)) return clean(cells[1].text())
        }
        return null
    }

    private fun parseGalleryCover(doc: Document): String? {
        val root = doc.selectFirst("#gd1") ?: return null
        for (node in root.select("[style]")) {
            for (match in CSS_URL.findAll(node.attr("style"))) {
                val normalized = normalizeUrl(match.groupValues[1]) ?: continue
                if (!isPlaceholderCover(normalized)) return normalized
            }
        }
        for (img in root.select("img")) {
            coverFromImg(img)?.let { return it }
        }
        return null
    }

    private fun parseGalleryTags(doc: Document): List<String> {
        val result = LinkedHashSet<String>()
        for (row in doc.select("#taglist table tr")) {
            val namespace = clean(row.selectFirst("td.tc")?.text()).trimEnd(':').trim()
            for (anchor in row.select("a")) {
                val text = clean(anchor.text())
                if (text.isEmpty()) continue
                val value = when {
                    text.contains(':') -> text
                    namespace.isNotEmpty() -> "$namespace:$text"
                    else -> text
                }
                result.add(value)
            }
        }
        if (result.isNotEmpty()) return result.toList()
        for (anchor in doc.select("#taglist a[href*=/tag/]")) {
            val href = anchor.attr("href")
            val marker = href.indexOf("/tag/")
            if (marker < 0) continue
            val raw = href.substring(marker + "/tag/".length)
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore('/')
            if (raw.isBlank()) continue
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }
                .getOrNull()
                ?: raw.replace("+", " ").replace("%20", " ")
            val value = clean(decoded)
            if (value.isNotEmpty()) result.add(value)
        }
        return result.toList()
    }

    private fun parsePostedAt(doc: Document): Long? {
        val value = gddValue(doc, "Posted") ?: return null
        val match = POSTED_AT.find(value) ?: return null
        val groups = match.groupValues
        return runCatching {
            LocalDateTime.of(
                groups[1].toInt(),
                groups[2].toInt(),
                groups[3].toInt(),
                groups[4].toInt(),
                groups[5].toInt(),
            ).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    private fun parseRating(doc: Document, html: String): Double? {
        val label = clean(doc.selectFirst("#rating_label")?.text())
        val fromLabel = RATING_LABEL.find(label)?.groupValues?.get(1)?.toDoubleOrNull()
        val fromJs = RATING_JS.find(html)?.groupValues?.get(1)?.toDoubleOrNull()
        return (fromLabel ?: fromJs)?.takeIf { it > 0.0 }
    }

    fun parseLanguageCode(tags: List<String>): String? {
        val raw = tags.firstOrNull { it.startsWith("language:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.let(::clean)
            ?.lowercase()
            .orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw == "zh" || raw == "cn" || raw.startsWith("zh-") || raw.startsWith("chinese") -> "zh"
            raw == "ja" || raw == "jp" || raw.startsWith("japanese") -> "ja"
            raw == "en" || raw.startsWith("english") -> "en"
            raw == "ko" || raw == "kr" || raw.startsWith("korean") -> "ko"
            else -> raw
        }
    }

    private fun extractRefs(doc: Document, expectedGid: String?): List<EhPageRef> {
        val refs = ArrayList<EhPageRef>()
        for (anchor in doc.select("#gdt a[href*=/s/]")) {
            val match = VIEWER_REF.find(anchor.attr("href")) ?: continue
            val pToken = match.groupValues[1]
            val gid = match.groupValues[2]
            val page = match.groupValues[3].toIntOrNull() ?: continue
            if (page <= 0 || pToken.isBlank()) continue
            if (expectedGid != null && gid != expectedGid) continue
            refs.add(EhPageRef(gid = gid, pageNumber = page, pToken = pToken))
        }
        return refs.sortedBy { it.pageNumber }.distinctBy { it.pageNumber }
    }

    // ---------------------------------------------------------------------------------------------
    // Viewer
    // ---------------------------------------------------------------------------------------------

    fun parseViewer(html: String): EhViewerPage {
        if (html.isBlank()) throw SourceException.Parse()
        val doc = parseDocument(html)
        val img = doc.selectFirst("img#img")
        val rawSrc = img?.attr("src")?.trim().orEmpty()
        if (img != null && rawSrc.isNotEmpty()) {
            if (BROKEN_IMAGE.containsMatchIn(rawSrc)) throw SourceException.RateLimited()
            val imageUrl = when {
                rawSrc.startsWith("//") -> "https:$rawSrc"
                rawSrc.startsWith("http://", ignoreCase = true) -> rawSrc
                rawSrc.startsWith("https://", ignoreCase = true) -> rawSrc
                else -> throw SourceException.Parse()
            }
            if (BROKEN_IMAGE.containsMatchIn(imageUrl)) throw SourceException.RateLimited()
            if (!isHttpImageUrl(imageUrl)) throw SourceException.Parse()
            return EhViewerPage(
                imageUrl = imageUrl,
                reloadKey = extractReloadKey(doc, html, img),
                width = parseDimension(html, img, XRES_JS, STYLE_WIDTH, "width"),
                height = parseDimension(html, img, YRES_JS, STYLE_HEIGHT, "height"),
            )
        }
        // Only treat prose as an error when a usable image element is absent: a normal gallery
        // page may legitimately contain phrases like "Too Many Pages" in its title/tags.
        detectError(doc, html, viewer = true)?.let { throw it }
        val visible = visibleText(doc)
        if (visible.contains("sad panda") || visible.contains("sadpanda")) {
            throw SourceException.Parse()
        }
        throw SourceException.Parse()
    }

    private fun extractReloadKey(doc: Document, html: String, img: Element): String? {
        val candidates = listOf(
            img.attr("onerror"),
            doc.selectFirst("#loadfail")?.attr("onclick").orEmpty(),
            html,
        )
        for (candidate in candidates) {
            val match = RELOAD_KEY.find(candidate) ?: continue
            val key = match.groupValues[1].trim()
            if (key.isNotEmpty()) return key
        }
        return null
    }

    private fun parseDimension(
        html: String,
        img: Element,
        jsRegex: Regex,
        styleRegex: Regex,
        attrName: String,
    ): Int? {
        jsRegex.find(html)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        styleRegex.find(img.attr("style"))?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it > 0 }
            ?.let { return it }
        return img.attr(attrName).trim().toIntOrNull()?.takeIf { it > 0 }
    }

    // ---------------------------------------------------------------------------------------------
    // Shared helpers
    // ---------------------------------------------------------------------------------------------

    private fun parseDocument(html: String): Document =
        Jsoup.parse(html, EhConstants.SITE_BASE_URL)

    private fun clean(raw: String?): String =
        raw.orEmpty().replace('\u00A0', ' ').replace(WHITESPACE, " ").trim()

    private fun isHttpImageUrl(value: String): Boolean {
        if (!value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        if (value.any { it.isWhitespace() || it.isISOControl() }) return false
        return runCatching { URI(value).host }.getOrNull()?.isNotBlank() == true
    }

    private fun normalizeUrl(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.startsWith("data:", ignoreCase = true)) return null
        if (value.startsWith("//")) return "https:$value"
        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
        ) {
            return value
        }
        return runCatching {
            URI("${EhConstants.SITE_BASE_URL}/").resolve(value.replace(" ", "%20")).toString()
        }.getOrNull()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }
    }

    private fun isPlaceholderCover(url: String): Boolean {
        if (url.startsWith("data:", ignoreCase = true)) return true
        val path = url.lowercase().substringBefore('#').substringBefore('?')
        return path.endsWith("/g/t.png") || path.endsWith("/g/td.png")
    }

    private fun coverFromImg(img: Element?): String? {
        if (img == null) return null
        val candidates = listOf(img.attr("data-src"), img.attr("src"))
        for (candidate in candidates) {
            val normalized = normalizeUrl(candidate) ?: continue
            if (!isPlaceholderCover(normalized)) return normalized
        }
        return null
    }

    private fun looksLikeGalleryPage(doc: Document): Boolean =
        doc.selectFirst("#gdt, #gn, #gj, #gdd, #gd1, #taglist, p.gpc") != null

    /**
     * Conservative error detection, only invoked when the expected page structure is missing.
     * Returns null when no known error signature is present.
     */
    private fun visibleText(doc: Document): String =
        clean(doc.title() + " " + doc.body()?.text().orEmpty()).lowercase()

    private fun detectError(doc: Document, rawHtml: String, viewer: Boolean): SourceException? {
        val text = visibleText(doc)
        if (isCloudflareChallenge(doc, rawHtml, text)) return SourceException.Parse()
        if (RATE_LIMIT_PHRASES.any { text.contains(it) }) return SourceException.RateLimited()
        val notFoundPhrases = if (viewer) VIEWER_NOT_FOUND_PHRASES else GALLERY_NOT_FOUND_PHRASES
        if (notFoundPhrases.any { text.contains(it) }) return SourceException.NotFound()
        return null
    }

    private fun isCloudflareChallenge(doc: Document, rawHtml: String, text: String): Boolean {
        val raw = rawHtml.lowercase()
        if (raw.contains("/cdn-cgi/challenge-platform") || raw.contains("cf-chl")) return true
        if (doc.title().lowercase().contains("just a moment")) return true
        return text.contains("just a moment")
    }
}
