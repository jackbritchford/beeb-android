// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Progress(val episode: Programme, val next: Programme?, val position: Long, val duration: Long, val completed: Boolean, val updated: Long) {
    val target get() = if (completed) next else episode
    fun json() = JSONObject().put("episode", episode.json()).put("next", next?.json()).put("position", position).put("duration", duration).put("completed", completed).put("updated", updated)
}
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("BeebLocal", Context.MODE_PRIVATE)
    fun saved(): List<Programme> = runCatching { JSONArray(prefs.getString("saved", "[]")).objects().map(Programme::restore) }.getOrDefault(emptyList())
    fun isSaved(p: Programme) = saved().any { it.id == p.id }
    fun toggle(p: Programme) {
        val all = saved().toMutableList(); if (!all.removeAll { it.id == p.id }) all.add(0, p)
        prefs.edit().putString("saved", JSONArray(all.map { it.json() }).toString()).apply()
    }
    fun history(): List<Progress> = runCatching {
        JSONArray(prefs.getString("history", "[]")).objects().map { j -> Progress(Programme.restore(j.getJSONObject("episode")), j.optJSONObject("next")?.let(Programme::restore), j.optLong("position"), j.optLong("duration"), j.optBoolean("completed"), j.optLong("updated")) }.sortedByDescending { it.updated }
    }.getOrDefault(emptyList())
    fun resume(p: Programme): Long = history().firstOrNull { it.episode.id == p.id && !it.completed }?.position ?: 0
    fun watchedEpisodes(): Set<String> = prefs.getStringSet("watchedEpisodes", null)
        ?: history().filter { it.completed }.map { it.episode.id }.toSet()

    fun setWatched(episodeId: String, watched: Boolean) {
        val current = watchedEpisodes()
        val updated = if (watched) current + episodeId else current - episodeId
        prefs.edit().putStringSet("watchedEpisodes", updated).apply()
    }

    fun clearWatchedEpisodes() {
        prefs.edit().putStringSet("watchedEpisodes", emptySet()).apply()
    }

    private fun saveHistory(records: List<Progress>, justFinished: String? = null) {
        val edit = prefs.edit()
        // Seed older installs before a newer episode replaces their last completed episode.
        val saved = prefs.getStringSet("watchedEpisodes", null)
        if (saved == null || justFinished != null && justFinished !in saved) {
            val watched = saved ?: watchedEpisodes()
            edit.putStringSet("watchedEpisodes", if (justFinished == null) watched else watched + justFinished)
        }
        edit.putString("history", JSONArray(records.map { it.json() }).toString()).apply()
    }

    fun update(p: Programme, next: Programme?, position: Long, duration: Long, ended: Boolean = false) {
        if (position < 5000 && !ended || duration <= 0) return
        val all = history().filterNot { it.episode.showId == p.showId }.toMutableList()
        val completed = Parsing.finished(position, duration, ended)
        all.add(0, Progress(p, next, position.coerceAtMost(duration), duration, completed, System.currentTimeMillis()))
        saveHistory(all.take(40), p.id.takeIf { completed })
    }
    fun remove(showId: String) { saveHistory(history().filterNot { it.episode.showId == showId }) }
    fun autoCaptions() = prefs.getBoolean("captionsOnRewind", true)
    fun autoCaptions(value: Boolean) { prefs.edit().putBoolean("captionsOnRewind", value).apply() }
}
