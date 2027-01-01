// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal object SavedListFile {
    const val NAME = "beeb-saved.json"
    private const val FORMAT = "beeb-saved-v1"
    private const val LIMIT = 4 * 1024 * 1024

    fun encode(programmes: List<Programme>): ByteArray {
        val entries = JSONArray()
        for (p in programmes) entries.put(JSONObject().put("id", p.id).put("title", p.title))
        return JSONObject().put("format", FORMAT).put("programmes", entries).toString().toByteArray(Charsets.UTF_8)
            .also { require(it.size <= LIMIT) { "Saved list is too large" } }
    }

    fun read(input: InputStream): List<Programme> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count <= LIMIT - bytes.size()) { "Saved list is too large" }
            bytes.write(buffer, 0, count)
        }
        return JsonReader(bytes.toByteArray().inputStream().reader(Charsets.UTF_8)).use { reader ->
            var format: String? = null
            var programmes: List<Programme>? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "format" -> format = reader.stringValue()
                    "programmes" -> programmes = readProgrammes(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            require(format == FORMAT && reader.peek() == JsonToken.END_DOCUMENT) { "Unknown Saved list format" }
            requireNotNull(programmes) { "Missing programmes" }
        }
    }

    private fun readProgrammes(reader: JsonReader): List<Programme> {
        val entries = linkedMapOf<String, Programme>()
        reader.beginArray()
        while (reader.hasNext()) {
            var id = ""
            var title = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id" -> id = reader.stringValue()
                    "title" -> title = reader.stringValue()
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            require(id.length == 8 && Parsing.pid(id) == id && title.isNotBlank()) { "Invalid saved programme" }
            entries.putIfAbsent(id, Programme(id, title))
        }
        reader.endArray()
        return entries.values.toList()
    }

    private fun JsonReader.stringValue(): String {
        require(peek() == JsonToken.STRING)
        return nextString()
    }
}
