// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

internal enum class BbcOneRegion(val service: String, val label: String) {
    DEFAULT("", "BBC default"),
    WALES("bbc_one_wales", "Wales"),
    SCOTLAND("bbc_one_scotland", "Scotland"),
    NORTHERN_IRELAND("bbc_one_northern_ireland", "Northern Ireland");

    fun channel(original: Channel): Channel {
        if (this == DEFAULT || original.id != DEFAULT_SERVICE) return original
        return Channel(service, "BBC One $label")
    }

    // Resolve both older London cards and the stable route used by regional launcher cards.
    fun resolveLink(id: String): String = when (id) {
        DEFAULT_SERVICE, LAUNCHER_ROUTE -> service.ifEmpty { DEFAULT_SERVICE }
        else -> id
    }

    companion object {
        private const val DEFAULT_SERVICE = "bbc_one_london"
        private const val LAUNCHER_ROUTE = "bbc_one"

        fun fromService(id: String?) = entries.firstOrNull { it.service == id } ?: DEFAULT
        fun launcherRoute(id: String) = if (fromService(id) == DEFAULT) id else LAUNCHER_ROUTE
    }
}
