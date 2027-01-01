// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Progress(val episode: Programme, val next: Programme?, val position: Long, val duration: Long, val completed: Boolean, val updated: Long) {
    // Older Continue Watching launches could save the playing episode as its own successor.
    private val successor get() = next?.takeUnless { it.id == episode.id }
    val target get() = if (completed) successor else episode
    val nextAfterTarget get() = if (completed) null else successor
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
    fun watchedEpisodes(): Set<String> = prefs.getStringSet("watchedEpisodes", null)
        ?: history().filter { it.completed }.map { it.episode.id }.toSet()

    fun setWatched(episodeId: String, watched: Boolean) = synchronized(historyLock) {
        val current = watchedEpisodes()
        val updated = if (watched) current + episodeId else current - episodeId
        prefs.edit().putStringSet("watchedEpisodes", updated).apply()
    }

    fun clearWatchedEpisodes() = synchronized(historyLock) {
        prefs.edit().putStringSet("watchedEpisodes", emptySet()).apply()
    }

    private companion object {
        val historyLock = Any()
        const val EARLIER_EPISODES = "earlierEpisodePositions"
        const val MAX_EARLIER_EPISODES = 80
    }

    private fun earlierEpisodes() = runCatching {
        JSONArray(prefs.getString(EARLIER_EPISODES, "[]")).objects()
    }.getOrDefault(emptyList())

    fun resume(p: Programme): Long = synchronized(historyLock) {
        val current = history().firstOrNull { it.episode.id == p.id }
        if (current != null) return@synchronized if (current.completed) 0L else current.position
        earlierEpisodes().firstOrNull { it.text("id") == p.id && it.text("showId") == p.showId }
            ?.optLong("position")?.coerceAtLeast(0L) ?: 0L
    }

    private fun writeHistory(records: List<Progress>, earlier: List<JSONObject>? = null, justFinished: String? = null) {
        val edit = prefs.edit().putString("history", JSONArray(records.map { it.json() }).toString())
        if (earlier != null) edit.putString(EARLIER_EPISODES, JSONArray(earlier.take(MAX_EARLIER_EPISODES)).toString())
        // Seed older installs before a newer episode replaces their last completed episode.
        val saved = prefs.getStringSet("watchedEpisodes", null)
        if (saved == null || justFinished != null && justFinished !in saved) {
            val watched = saved ?: watchedEpisodes()
            edit.putStringSet("watchedEpisodes", if (justFinished == null) watched else watched + justFinished)
        }
        edit.apply()
    }

    fun update(p: Programme, next: Programme?, position: Long, duration: Long, ended: Boolean = false) {
        if (position < 5000 && !ended || duration <= 0) return
        synchronized(historyLock) {
            val history = history()
            val previous = history.firstOrNull { it.episode.showId == p.showId }
            val current = Progress(p, next, position.coerceAtMost(duration), duration,
                Parsing.finished(position, duration, ended), System.currentTimeMillis())
            val records = (listOf(current) + history.filterNot { it.episode.showId == p.showId }).take(40)
            val switched = previous != null && previous.episode.id != p.id
            val evicted = previous == null && history.size >= 40
            val earlier: List<JSONObject>? = if (switched || evicted) {
                val shows = records.mapTo(mutableSetOf()) { it.episode.showId }
                buildList {
                    if (previous != null && !previous.completed) add(JSONObject()
                        .put("id", previous.episode.id).put("showId", p.showId).put("position", previous.position))
                    addAll(earlierEpisodes().filter { it.text("id") != p.id && it.text("showId") in shows })
                }
            } else null
            writeHistory(records, earlier, p.id.takeIf { current.completed })
        }
    }

    fun remove(showId: String) = synchronized(historyLock) {
        writeHistory(history().filterNot { it.episode.showId == showId }, earlierEpisodes().filterNot { it.text("showId") == showId })
    }
    fun autoCaptions() = prefs.getBoolean("captionsOnRewind", true)
    fun autoCaptions(value: Boolean) { prefs.edit().putBoolean("captionsOnRewind", value).apply() }
}
