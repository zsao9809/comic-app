package com.baimiao.reader.data.local

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter
    fun stringListToJson(value: List<String>?): String =
        if (value.isNullOrEmpty()) "[]" else Json.encodeToString(StringListSerializer, value)

    @TypeConverter
    fun jsonToStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching { Json.decodeFromString(StringListSerializer, value) }
            .getOrDefault(emptyList())
    }

    private companion object {
        val StringListSerializer = ListSerializer(String.serializer())
    }
}
