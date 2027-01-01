// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

internal enum class LiveTvRegion(val service: String, val label: String, val bbcTwoService: String = "") {
    DEFAULT("", "BBC default"),
    WALES("bbc_one_wales", "Wales", "bbc_two_wales_digital"),
    SCOTLAND("bbc_one_scotland", "Scotland"),
    NORTHERN_IRELAND("bbc_one_northern_ireland", "Northern Ireland", "bbc_two_northern_ireland_digital"),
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

    fun channel(original: Channel): Channel = when {
        original.id == BBC_ONE_DEFAULT && service.isNotEmpty() -> Channel(service, "BBC One $label")
        original.id == BBC_TWO_DEFAULT && bbcTwoService.isNotEmpty() -> Channel(bbcTwoService, "BBC Two $label")
        else -> original
    }

    fun resolveLink(id: String): String = when (id) {
        BBC_ONE_DEFAULT, "bbc_one" -> service.ifEmpty { BBC_ONE_DEFAULT }
        BBC_TWO_DEFAULT, "bbc_two" -> bbcTwoService.ifEmpty { BBC_TWO_DEFAULT }
        else -> id
    }

    companion object {
        private const val BBC_ONE_DEFAULT = "bbc_one_london"
        private const val BBC_TWO_DEFAULT = "bbc_two_england"

        fun fromService(id: String?) = entries.firstOrNull { it.service == id } ?: DEFAULT

        fun launcherRoute(id: String): String = when {
            entries.any { it.service.isNotEmpty() && it.service == id } -> "bbc_one"
            entries.any { it.bbcTwoService.isNotEmpty() && it.bbcTwoService == id } -> "bbc_two"
            else -> id
        }
    }
}
