// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent

internal data class EpisodeLink(val pid: String, val restart: Boolean) {
    companion object {
        private val path = Regex("/([b-df-hj-np-tv-z0-9]{8})")

        fun parse(intent: Intent): EpisodeLink? {
            val uri = intent.data ?: return null
            if (intent.action != Intent.ACTION_VIEW || uri.scheme != "beeb" || uri.encodedAuthority != "episode") return null
            if (uri.fragment != null) return null
            val restart = when (uri.encodedQuery) {
                null -> false
                "restart=1" -> true
                else -> return null
            }
            val pid = path.matchEntire(uri.encodedPath.orEmpty())?.groupValues?.get(1) ?: return null
            return EpisodeLink(pid, restart)
        }
    }
}
