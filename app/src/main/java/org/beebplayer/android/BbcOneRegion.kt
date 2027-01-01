// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

internal enum class BbcOneRegion(val service: String, val label: String) {
    DEFAULT("", "BBC default"),
    WALES("bbc_one_wales", "Wales"),
    SCOTLAND("bbc_one_scotland", "Scotland"),
    NORTHERN_IRELAND("bbc_one_northern_ireland", "Northern Ireland"),
    CHANNEL_ISLANDS("bbc_one_channel_islands", "Channel Islands"),
    EAST("bbc_one_east", "East"),
    EAST_MIDLANDS("bbc_one_east_midlands", "East Midlands"),
    EAST_YORKSHIRE("bbc_one_east_yorkshire", "East Yorks & Lincs"),
    LONDON("bbc_one_london", "London"),
    NORTH_EAST("bbc_one_north_east", "North East & Cumbria"),
    NORTH_WEST("bbc_one_north_west", "North West"),
    OXFORDSHIRE("bbc_one_oxford", "Oxfordshire"),
    SOUTH("bbc_one_south", "South"),
    SOUTH_EAST("bbc_one_south_east", "South East"),
    SOUTH_WEST("bbc_one_south_west", "South West"),
    WEST("bbc_one_west", "West"),
    WEST_MIDLANDS("bbc_one_west_midlands", "West Midlands"),
    YORKSHIRE("bbc_one_yorks", "Yorkshire");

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
