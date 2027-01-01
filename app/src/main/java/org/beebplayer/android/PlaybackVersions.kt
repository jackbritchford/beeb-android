// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.json.JSONObject
import java.time.Instant
import java.util.Locale

enum class PlaybackEdition(val label: String) {
    STANDARD("Standard"), DESCRIBED("Audio described"), SIGNED("Signed");

    companion object {
        fun fromKind(kind: String): PlaybackEdition {
            val value = kind.lowercase(Locale.ROOT)
            return when {
                "signed" in value -> SIGNED
                "describ" in value -> DESCRIBED
                else -> STANDARD
            }
        }
        fun restore(name: String?) = entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

object PlaybackVersions {
    fun episode(data: String, id: String): JSONObject = try {
        JSONObject(data).list("episodes").firstOrNull { it.text("id") == id }
            ?: error("BBC's episode service returned details for a different episode.")
    } catch (_: org.json.JSONException) { error("BBC's episode service returned unreadable details. Please try again later.") }
    fun available(episode: JSONObject, now: Instant = Instant.now(), preferred: PlaybackEdition = PlaybackEdition.STANDARD): List<JSONObject> {
        val usable = episode.list("versions").filter { v ->
            val edition = PlaybackEdition.fromKind(v.text("kind"))
            val availability = v.optJSONObject("availability")
            fun date(key: String) = availability?.text(key)?.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
            val start = date("start"); val end = date("end")
            v.text("id").matches(Regex("[a-z0-9]{8}")) && (edition == preferred || edition == PlaybackEdition.STANDARD) &&
                (start == null || start <= now) && (end == null || now < end)
        }
        return usable.sortedWith(compareByDescending<JSONObject> { PlaybackEdition.fromKind(it.text("kind")) == preferred }
            .thenByDescending { it.optBoolean("uhd") }).distinctBy { it.text("id") }
    }
}
