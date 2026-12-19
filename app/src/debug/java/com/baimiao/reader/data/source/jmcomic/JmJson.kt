package com.baimiao.reader.data.source.jmcomic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The JM mobile API mixes strings and numbers for the same field depending on the endpoint, so the
 * payload is parsed as plain [JsonElement] trees instead of typed DTOs.
 */

internal fun JsonElement?.jmText(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    val content = primitive.content
    return content.takeIf { it.isNotBlank() && it != "null" }
}

internal fun JsonObject.jmText(key: String): String? = this[key].jmText()

internal fun JsonElement?.jmStrings(): List<String> = (this as? JsonArray)
    ?.mapNotNull { element -> (element as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" } }
    ?: emptyList()

internal fun JsonObject.jmStrings(key: String): List<String> = this[key].jmStrings()

internal fun JsonObject.jmObjects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

internal fun JsonObject.jmObject(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.jmInt(key: String): Int? = this[key].jmText()?.toIntOrNull()
