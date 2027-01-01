// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.json.JSONObject

internal object CatalogueGenres {
    // Top-level genres returned by the BBC category directory. Other tags can describe regions or editions.
    val labels = mapOf(
        "arts" to "Arts", "comedy" to "Comedy", "documentaries" to "Documentaries",
        "drama-and-soaps" to "Drama & Soaps", "entertainment" to "Entertainment", "films" to "Films",
        "food" to "Food", "archive" to "From the Archive", "history" to "History", "lifestyle" to "Lifestyle",
        "music" to "Music", "news" to "News", "science-and-nature" to "Science & Nature", "sport" to "Sport"
    )

    fun read(row: JSONObject): Set<String> {
        val categories = row.optJSONArray("categories") ?: return emptySet()
        return buildSet {
            for (index in 0 until categories.length()) {
                val id = categories.optString(index)
                if (id in labels) add(id)
            }
        }
    }
}
