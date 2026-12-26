package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.Place

/** An app never suggested at a place. [app] is null once it is gone from the phone. */
data class BlockedApp(val pkg: String, val label: String, val app: AppEntry?)

data class PlaceRow(val place: Place, val here: Boolean, val blocked: List<BlockedApp>)

/** Every place, the most visited first. Two with the same name stay two. */
internal fun placeRows(places: List<Place>, meta: List<AppMeta>, apps: List<AppEntry>, here: Long?): List<PlaceRow> {
    val byPkg = apps.associateBy { it.pkg }
    return places.sortedByDescending { it.visitCount }.map { place ->
        val blocked = meta.filter { place.id in it.excludedPlaces }.map { BlockedApp(it.pkg, byPkg[it.pkg]?.label ?: it.label, byPkg[it.pkg]) }
        PlaceRow(place, place.id == here, blocked.sortedBy { it.label.lowercase() })
    }
}

internal fun placeWords(place: Place): String =
    "${countWords(place.visitCount, "visit")}, known by its ${if (place.bssids.isNotEmpty()) "Wi-Fi" else "location"}"
