package com.baimiao.reader.data.sync

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Strict `baimiao-sync` v1 encoder/decoder (protocol §3).
 *
 * Parsing is done manually over [JsonElement] trees so no lenient default, coercion, or unknown
 * enum fallback can sneak a malformed record into a merge.
 */
object SyncCodec {
    const val MAX_BYTES: Long = MAX_SYNC_BYTES
    const val VERSION_TOO_NEW_MESSAGE: String = "同步文件来自更新版本的应用，请先升级"

    private val json = Json {
        isLenient = false
        allowSpecialFloatingPointValues = false
        ignoreUnknownKeys = false
    }

    private val INT_MIN = BigInteger.valueOf(Int.MIN_VALUE.toLong())
    private val INT_MAX = BigInteger.valueOf(Int.MAX_VALUE.toLong())
    private val LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE)
    private val LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE)

    /**
     * Encodes [pkg] as canonical, pretty-free JSON sorted by primary key. `exportedAt` is taken
     * from [SyncPackage.exportedAt] when present, otherwise from [nowMillis].
     */
    fun encode(
        pkg: SyncPackage,
        nowMillis: Long = System.currentTimeMillis(),
        maxBytes: Long = MAX_BYTES,
    ): String = String(encodeToBytes(pkg, nowMillis, maxBytes), Charsets.UTF_8)

    fun encodeToBytes(
        pkg: SyncPackage,
        nowMillis: Long = System.currentTimeMillis(),
        maxBytes: Long = MAX_BYTES,
    ): ByteArray {
        SyncValidator.validateForWrite(pkg)
        val canonical = SyncValidator.sorted(pkg)
        val root = encodeEnvelope(canonical, nowMillis)
        val bytes = root.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size.toLong() > maxBytes) throw tooLarge()
        return bytes
    }

    fun decode(
        bytes: ByteArray,
        maxBytes: Long = MAX_BYTES,
    ): SyncPackage {
        if (bytes.size.toLong() > maxBytes) throw tooLarge()
        val text = decodeUtf8Strict(bytes)
        return parseText(text)
    }

    fun decode(
        text: String,
        maxBytes: Long = MAX_BYTES,
    ): SyncPackage {
        val size = text.toByteArray(Charsets.UTF_8).size.toLong()
        if (size > maxBytes) throw tooLarge()
        return parseText(text)
    }

    /** Validates model invariants only; used before merging/overwriting from trusted callers. */
    internal fun validatePackage(pkg: SyncPackage) = SyncValidator.validateForWrite(pkg)

    // ---------------------------------------------------------------------------------------------
    // Encoding
    // ---------------------------------------------------------------------------------------------

    private fun encodeEnvelope(pkg: SyncPackage, nowMillis: Long): JsonObject = buildJsonObject {
        put("format", SYNC_FORMAT)
        put("formatVersion", SYNC_FORMAT_VERSION)
        put("source", pkg.source)
        put("exportedAt", pkg.exportedAt ?: requireValidTimestamp(nowMillis, "exportedAt"))
        putJsonObject("tables") {
            put("bookshelf", JsonArray(pkg.bookshelf.map(::encodeBookshelf)))
            put("history", JsonArray(pkg.history.map(::encodeHistory)))
            put("chapterProgress", JsonArray(pkg.chapterProgress.map(::encodeChapterProgress)))
        }
        putJsonObject("summary") {
            put("bookshelf", pkg.bookshelf.size)
            put("history", pkg.history.size)
            put("chapterProgress", pkg.chapterProgress.size)
        }
    }

    private fun encodeBookshelf(record: BookshelfRecord): JsonObject = buildJsonObject {
        val comic = record.comic
        putJsonObject("comic") {
            put("sourceId", comic.sourceId)
            put("id", comic.id)
            put("title", comic.title)
            put("altTitle", comic.altTitle.toJsonOrNull())
            put("description", comic.description.toJsonOrNull())
            put("coverUrl", comic.coverUrl.toJsonOrNull())
            put("author", comic.author.toJsonOrNull())
            put("artist", comic.artist.toJsonOrNull())
            put("status", comic.status)
            put("contentRating", comic.contentRating)
            put("tags", JsonArray(comic.tags.map(::JsonPrimitive)))
            put("year", comic.year.toJsonOrNull())
            put("originalLanguage", comic.originalLanguage.toJsonOrNull())
            put("availableLanguages", JsonArray(comic.availableLanguages.map(::JsonPrimitive)))
            put("latestChapter", comic.latestChapter.toJsonOrNull())
            put("followedCount", comic.followedCount.toJsonOrNull())
            put("updatedAt", comic.updatedAt.toJsonOrNull())
        }
        put("addedAt", record.addedAt)
        put("updatedAt", record.updatedAt)
    }

    private fun encodeHistory(record: HistoryRecord): JsonObject = buildJsonObject {
        put("sourceId", record.sourceId)
        put("mangaId", record.mangaId)
        put("comicTitle", record.comicTitle)
        put("comicAuthor", record.comicAuthor.toJsonOrNull())
        put("comicCoverUrl", record.comicCoverUrl.toJsonOrNull())
        put("comicDescription", record.comicDescription.toJsonOrNull())
        put("comicStatus", record.comicStatus)
        put("comicTags", JsonArray(record.comicTags.map(::JsonPrimitive)))
        put("chapterId", record.chapterId)
        put("chapterTitle", record.chapterTitle)
        put("chapterNumber", record.chapterNumber.toJsonOrNull())
        put("chapterIndex", record.chapterIndex)
        put("pageIndex", record.pageIndex)
        put("pageCount", record.pageCount)
        put("verticalOffset", record.verticalOffset)
        put("updatedAt", record.updatedAt)
    }

    private fun encodeChapterProgress(record: ChapterProgressRecord): JsonObject = buildJsonObject {
        put("sourceId", record.sourceId)
        put("chapterId", record.chapterId)
        put("mangaId", record.mangaId)
        put("mangaTitle", record.mangaTitle)
        put("chapterTitle", record.chapterTitle)
        put("pageIndex", record.pageIndex)
        put("pageCount", record.pageCount)
        put("verticalOffset", record.verticalOffset)
        put("completed", record.completed)
        put("markedRead", record.markedRead)
        put("updatedAt", record.updatedAt)
    }

    private fun String?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
    private fun Int?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
    private fun Long?.toJsonOrNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull

    // ---------------------------------------------------------------------------------------------
    // Decoding
    // ---------------------------------------------------------------------------------------------

    private fun parseText(text: String): SyncPackage {
        val rootElement = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw invalidJson(e)
        } catch (e: IllegalArgumentException) {
            throw invalidJson(e)
        }
        val root = rootElement as? JsonObject ?: fail("同步文件顶层必须是 JSON 对象")

        val formatElement = root["format"]
        if (formatElement !is JsonPrimitive || !formatElement.isString || formatElement.content != SYNC_FORMAT) {
            fail("format 必须为 \"$SYNC_FORMAT\"")
        }

        val versionElement = root["formatVersion"] ?: fail("缺少 formatVersion")
        val version = (versionElement as? JsonPrimitive)?.integerBigIntegerOrNull()
            ?: fail("formatVersion 必须是整数")
        if (version > BigInteger.ONE) throw SyncException(VERSION_TOO_NEW_MESSAGE)
        if (version != BigInteger.ONE) fail("不支持的 formatVersion：$version")

        val source = root.requiredString("source", "envelope")
        if (source.isBlank()) fail("source 不能为空")
        // exportedAt may be absent, but when present it must be a nonnegative JSON integer.
        val exportedAt = root["exportedAt"]?.longValue("envelope.exportedAt", nonNegative = true)

        val tablesElement = root["tables"] ?: fail("缺少 tables")
        val tables = tablesElement as? JsonObject ?: fail("tables 必须是 JSON 对象")

        val bookshelfArray = tableArray(tables, "bookshelf")
        val historyArray = tableArray(tables, "history")
        val chapterProgressArray = tableArray(tables, "chapterProgress")

        // Validate every record in every table before any duplicate resolution.
        val bookshelf = bookshelfArray.mapIndexed { index, element ->
            parseBookshelf(element, "tables.bookshelf[$index]")
        }
        val history = historyArray.mapIndexed { index, element ->
            parseHistory(element, "tables.history[$index]")
        }
        val chapterProgress = chapterProgressArray.mapIndexed { index, element ->
            parseChapterProgress(element, "tables.chapterProgress[$index]")
        }

        return SyncValidator.dedupe(
            SyncPackage(
                source = source,
                exportedAt = exportedAt,
                bookshelf = bookshelf,
                history = history,
                chapterProgress = chapterProgress,
            ),
        )
    }

    private fun tableArray(tables: JsonObject, name: String): JsonArray {
        val element = tables[name] ?: return JsonArray(emptyList())
        return element as? JsonArray ?: fail("tables.$name 必须是数组")
    }

    private fun parseBookshelf(element: JsonElement, path: String): BookshelfRecord {
        val obj = element.asObject(path)
        val comicObj = (obj["comic"] ?: fail("$path.comic 缺失")).asObject("$path.comic")
        val comicPath = "$path.comic"
        val comic = ComicRecord(
            sourceId = comicObj.requiredKey("sourceId", comicPath),
            id = comicObj.requiredKey("id", comicPath),
            title = comicObj.requiredString("title", comicPath),
            status = comicObj.requiredEnum("status", comicPath, PUBLICATION_STATUS_WIRE_VALUES),
            contentRating = comicObj.requiredEnum("contentRating", comicPath, CONTENT_RATING_WIRE_VALUES),
            altTitle = comicObj.nullableString("altTitle", comicPath),
            description = comicObj.nullableString("description", comicPath),
            coverUrl = comicObj.nullableString("coverUrl", comicPath),
            author = comicObj.nullableString("author", comicPath),
            artist = comicObj.nullableString("artist", comicPath),
            tags = comicObj.stringArray("tags", comicPath),
            year = comicObj.nullableInt("year", comicPath),
            originalLanguage = comicObj.nullableString("originalLanguage", comicPath),
            availableLanguages = comicObj.stringArray("availableLanguages", comicPath),
            latestChapter = comicObj.nullableString("latestChapter", comicPath),
            followedCount = comicObj.nullableInt("followedCount", comicPath),
            updatedAt = comicObj.nullableLong("updatedAt", comicPath, nonNegative = true),
        )
        val addedAt = obj.requiredLong("addedAt", path, nonNegative = true)
        val updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true)
        return BookshelfRecord(comic = comic, addedAt = addedAt, updatedAt = updatedAt)
    }

    private fun parseHistory(element: JsonElement, path: String): HistoryRecord {
        val obj = element.asObject(path)
        val sourceId = obj.requiredKey("sourceId", path)
        val mangaId = obj.requiredKey("mangaId", path)
        val comicTitle = obj.requiredString("comicTitle", path)
        val chapterId = obj.requiredKey("chapterId", path)
        val chapterTitle = obj.requiredString("chapterTitle", path)
        val pageIndex = obj.requiredInt("pageIndex", path, nonNegative = true)
        val pageCount = obj.requiredInt("pageCount", path, nonNegative = true)
        validatePageState(pageIndex, pageCount, path)
        val updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true)
        return HistoryRecord(
            sourceId = sourceId,
            mangaId = mangaId,
            comicTitle = comicTitle,
            chapterId = chapterId,
            chapterTitle = chapterTitle,
            pageIndex = pageIndex,
            pageCount = pageCount,
            updatedAt = updatedAt,
            comicAuthor = obj.nullableString("comicAuthor", path),
            comicCoverUrl = obj.nullableString("comicCoverUrl", path),
            comicDescription = obj.nullableString("comicDescription", path),
            comicStatus = obj.optionalEnum("comicStatus", path, PUBLICATION_STATUS_WIRE_VALUES, "unknown"),
            comicTags = obj.stringArray("comicTags", path),
            chapterNumber = obj.nullableString("chapterNumber", path),
            chapterIndex = obj.optionalInt("chapterIndex", path, default = 0, nonNegative = true),
            verticalOffset = obj.optionalInt("verticalOffset", path, default = 0, nonNegative = true),
        )
    }

    private fun parseChapterProgress(element: JsonElement, path: String): ChapterProgressRecord {
        val obj = element.asObject(path)
        val sourceId = obj.requiredKey("sourceId", path)
        val chapterId = obj.requiredKey("chapterId", path)
        val mangaId = obj.requiredKey("mangaId", path)
        val mangaTitle = obj.requiredString("mangaTitle", path)
        val chapterTitle = obj.requiredString("chapterTitle", path)
        val pageIndex = obj.requiredInt("pageIndex", path, nonNegative = true)
        val pageCount = obj.requiredInt("pageCount", path, nonNegative = true)
        validatePageState(pageIndex, pageCount, path)
        val completed = obj.requiredBoolean("completed", path)
        val updatedAt = obj.requiredLong("updatedAt", path, nonNegative = true)
        return ChapterProgressRecord(
            sourceId = sourceId,
            chapterId = chapterId,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            chapterTitle = chapterTitle,
            pageIndex = pageIndex,
            pageCount = pageCount,
            completed = completed,
            updatedAt = updatedAt,
            verticalOffset = obj.optionalInt("verticalOffset", path, default = 0, nonNegative = true),
            markedRead = obj.optionalBoolean("markedRead", path, default = false),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Strict JSON field readers
    // ---------------------------------------------------------------------------------------------

    private fun JsonElement.asObject(path: String): JsonObject =
        this as? JsonObject ?: fail("$path 必须是 JSON 对象")

    private fun JsonObject.requiredString(key: String, path: String): String {
        val value = this[key] ?: fail("$path.$key 缺失")
        return value.stringValueOrNull() ?: fail("$path.$key 必须是字符串")
    }

    private fun JsonObject.requiredKey(key: String, path: String): String {
        val value = requiredString(key, path)
        if (value.isBlank()) fail("$path.$key 不能为空")
        return value
    }

    private fun JsonObject.nullableString(key: String, path: String): String? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return value.stringValueOrNull() ?: fail("$path.$key 必须是字符串或 null")
    }

    private fun JsonObject.requiredEnum(key: String, path: String, allowed: Set<String>): String {
        val value = requiredString(key, path)
        if (value !in allowed) fail("$path.$key 取值非法：$value")
        return value
    }

    private fun JsonObject.optionalEnum(
        key: String,
        path: String,
        allowed: Set<String>,
        default: String,
    ): String {
        val value = this[key] ?: return default
        if (value is JsonNull) return default
        val text = value.stringValueOrNull() ?: fail("$path.$key 必须是字符串或 null")
        if (text !in allowed) fail("$path.$key 取值非法：$text")
        return text
    }

    private fun JsonElement.stringValueOrNull(): String? {
        if (this !is JsonPrimitive || !isString) return null
        return content
    }

    private fun JsonObject.stringArray(key: String, path: String): List<String> {
        val value = this[key] ?: return emptyList()
        if (value is JsonNull) return emptyList()
        val array = value as? JsonArray ?: fail("$path.$key 必须是字符串数组")
        return array.mapIndexed { index, element ->
            element.stringValueOrNull() ?: fail("$path.$key[$index] 必须是字符串")
        }
    }

    private fun JsonObject.requiredLong(key: String, path: String, nonNegative: Boolean): Long {
        val value = this[key] ?: fail("$path.$key 缺失")
        return value.longValue("$path.$key", nonNegative)
    }

    private fun JsonObject.nullableLong(key: String, path: String, nonNegative: Boolean): Long? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return value.longValue("$path.$key", nonNegative)
    }

    private fun JsonElement.longValue(field: String, nonNegative: Boolean): Long {
        val big = (this as? JsonPrimitive)?.integerBigIntegerOrNull()
            ?: fail("$field 必须是整数" + if (nonNegative) "（非负）" else "")
        if (nonNegative && big < BigInteger.ZERO) fail("$field 不能为负数")
        if (big < LONG_MIN || big > LONG_MAX) fail("$field 超出整数范围")
        return big.toLong()
    }

    private fun JsonObject.requiredInt(key: String, path: String, nonNegative: Boolean): Int {
        val value = this[key] ?: fail("$path.$key 缺失")
        return value.intValue("$path.$key", nonNegative)
    }

    private fun JsonObject.optionalInt(
        key: String,
        path: String,
        default: Int,
        nonNegative: Boolean,
    ): Int {
        val value = this[key] ?: return default
        if (value is JsonNull) return default
        return value.intValue("$path.$key", nonNegative)
    }

    private fun JsonObject.nullableInt(key: String, path: String): Int? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return value.intValue("$path.$key", nonNegative = false)
    }

    private fun JsonElement.intValue(field: String, nonNegative: Boolean): Int {
        val big = (this as? JsonPrimitive)?.integerBigIntegerOrNull()
            ?: fail("$field 必须是整数" + if (nonNegative) "（非负）" else "")
        if (nonNegative && big < BigInteger.ZERO) fail("$field 不能为负数")
        if (big < INT_MIN || big > INT_MAX) fail("$field 超出整数范围")
        return big.toInt()
    }

    private fun JsonObject.requiredBoolean(key: String, path: String): Boolean {
        val value = this[key] ?: fail("$path.$key 缺失")
        return value.booleanValueOrNull() ?: fail("$path.$key 必须是布尔值")
    }

    private fun JsonObject.optionalBoolean(key: String, path: String, default: Boolean): Boolean {
        val value = this[key] ?: return default
        if (value is JsonNull) return default
        return value.booleanValueOrNull() ?: fail("$path.$key 必须是布尔值")
    }

    private fun JsonElement.booleanValueOrNull(): Boolean? {
        if (this is JsonNull || this !is JsonPrimitive || isString) return null
        return booleanOrNull
    }

    /** Strict JSON integer lexical check: optional `-` followed only by ASCII digits. */
    private fun JsonPrimitive.integerBigIntegerOrNull(): BigInteger? {
        if (this is JsonNull || isString) return null
        if (booleanOrNull != null) return null
        val raw = content
        if (raw.isEmpty()) return null
        val start = if (raw[0] == '-') 1 else 0
        if (start == raw.length) return null
        for (index in start until raw.length) {
            if (raw[index] !in '0'..'9') return null
        }
        return try {
            BigInteger(raw)
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun validatePageState(pageIndex: Int, pageCount: Int, path: String) {
        if (pageCount > 0) {
            if (pageIndex >= pageCount) fail("$path.pageIndex 必须小于 pageCount")
        } else if (pageIndex != 0) {
            fail("$path.pageCount 为 0 时 pageIndex 必须为 0")
        }
    }

    private fun requireValidTimestamp(value: Long, field: String): Long {
        if (value < 0) fail("$field 不能为负数")
        return value
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw SyncException("同步文件格式错误：文件不是有效的 UTF-8 文本", e)
        }
    }

    private fun tooLarge(): SyncException =
        SyncException("同步文件过大，超过 32 MiB 上限，已拒绝处理")

    private fun invalidJson(cause: Throwable): SyncException =
        SyncException("同步文件格式错误：不是有效的 JSON", cause)

    private fun fail(detail: String): Nothing = throw SyncException("同步文件格式错误：$detail")
}
