package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.HomeLayout as HomeLayoutProto

/** The parts of home, stacked up from the bottom of the screen. */
enum class HomeZone(val title: String) {
    WIDGETS("Widgets"), PEOPLE("People you call"), ROW("Suggested apps"), DOCK("Dock"), SEARCH("Search bar");
}

enum class SearchPosition { BOTTOM, TOP, HIDDEN }

/** What home turns into when it is put away. */
enum class AwayForm(val title: String) { BUBBLE("Bubble"), HOLE("Black hole"), CAT("Cat") }

/**
 * How home is laid out. Each part's own menu changes it. [order] holds every [HomeZone] once, top to
 * bottom; [HomeZone.SEARCH] is drawn there only while [search] is BOTTOM. [dockSlots] 0 turns the dock off.
 */
data class HomeLayout(
    val order: List<HomeZone> = HomeZone.entries,
    val search: SearchPosition = SearchPosition.BOTTOM,
    val dockSlots: Int = 5,
    val peopleHidden: Boolean = false,
    val rowHidden: Boolean = false,
    /** How many lines of tiles the suggested apps take. */
    val rowLines: Int = MAX_LINES,
    /** Home is out of the wallpaper's way. */
    val putAway: Boolean = false,
    /** What it is then; null is another one every day. */
    val awayForm: AwayForm? = AwayForm.BUBBLE,
    /** Home is put away whenever he comes home, until he taps it. */
    val startsAway: Boolean = false,
) {
    /** How many apps the row shows. */
    val rowSlots: Int get() = if (rowHidden) 0 else rowLines * TILES_IN_LINE

    /** What home put away is on [day], counted from 1970. */
    fun formOn(day: Long): AwayForm = awayForm ?: AwayForm.entries[Math.floorMod(day, AwayForm.entries.size)]

    /** The zones drawn in the bottom stack, in order (hidden ones left out). */
    val visible: List<HomeZone>
        get() = order.filter { if (it == HomeZone.SEARCH) search == SearchPosition.BOTTOM else !isHidden(it) }

    fun isHidden(z: HomeZone): Boolean = when (z) {
        HomeZone.WIDGETS -> false // without widgets there is nothing to hide
        HomeZone.PEOPLE -> peopleHidden
        HomeZone.ROW -> rowHidden
        HomeZone.DOCK -> dockSlots == 0
        HomeZone.SEARCH -> search == SearchPosition.HIDDEN
    }

    /** Hide or show [z]; a shown dock comes back at its default size. */
    fun withHidden(z: HomeZone, hidden: Boolean): HomeLayout = when (z) {
        HomeZone.WIDGETS -> this
        HomeZone.PEOPLE -> copy(peopleHidden = hidden)
        HomeZone.ROW -> copy(rowHidden = hidden)
        HomeZone.DOCK -> copy(dockSlots = if (hidden) 0 else dockSlots.takeIf { it > 0 } ?: DEFAULT.dockSlots)
        HomeZone.SEARCH -> copy(search = if (hidden) SearchPosition.HIDDEN else if (search == SearchPosition.HIDDEN) SearchPosition.BOTTOM else search)
    }

    /** Whether [z] can trade places with the visible zone above it ([up]) or below it. */
    fun canMove(z: HomeZone, up: Boolean): Boolean = neighbour(z, up) != null

    /** [z] and the visible zone above it ([up]) or below it trade places. */
    fun moved(z: HomeZone, up: Boolean): HomeLayout {
        val other = neighbour(z, up) ?: return this
        return copy(order = order.map { if (it == z) other else if (it == other) z else it })
    }

    private fun neighbour(z: HomeZone, up: Boolean): HomeZone? {
        val i = visible.indexOf(z).takeIf { it >= 0 } ?: return null
        return visible.getOrNull(if (up) i - 1 else i + 1)
    }

    fun normalized(): HomeLayout = copy(
        order = complete(order.distinct()),
        dockSlots = dockSlots.coerceIn(0, MAX_DOCK),
        rowLines = rowLines.coerceIn(1, MAX_LINES),
    )

    fun toProto(): HomeLayoutProto = HomeLayoutProto.newBuilder()
        .addAllOrder(order.map { it.name })
        .setSearch(search.ordinal)
        .setDockSlots(dockSlots)
        .setPeopleHidden(peopleHidden)
        .setRowHidden(rowHidden)
        .setRowLinesOfTiles(rowLines)
        .setPutAway(putAway)
        .setAwayForm(awayForm?.ordinal ?: AwayForm.entries.size)
        .setStartsAway(startsAway)
        .build()

    companion object {
        const val MAX_DOCK = 7
        /** A layout from when tiles had sizes can say 3; that held as many apps as two lines do now. */
        const val MAX_LINES = 2
        const val TILES_IN_LINE = 4
        val DEFAULT = HomeLayout()

        /** A zone that is new since the layout was saved goes right above the one that comes after it by default. */
        private fun complete(order: List<HomeZone>): List<HomeZone> = HomeZone.entries.reversed().fold(order) { all, z ->
            if (z in all) all else all.toMutableList().apply { add(HomeZone.entries.drop(z.ordinal + 1).firstNotNullOfOrNull { n -> indexOf(n).takeIf { it >= 0 } } ?: size, z) }
        }

        fun of(p: HomeLayoutProto): HomeLayout = HomeLayout(
            order = p.orderList.mapNotNull { n -> HomeZone.entries.firstOrNull { it.name == n } },
            search = SearchPosition.entries.getOrElse(p.search) { SearchPosition.BOTTOM },
            dockSlots = p.dockSlots,
            peopleHidden = p.peopleHidden,
            rowHidden = p.rowHidden,
            rowLines = if (p.rowLinesOfTiles == 0) MAX_LINES else p.rowLinesOfTiles,
            putAway = p.putAway,
            awayForm = AwayForm.entries.getOrNull(p.awayForm),
            startsAway = p.startsAway,
        ).normalized()
    }
}

object HomeLayouts {
    /** The stored layout, or the default one when none was saved. */
    fun of(s: AugurSettings): HomeLayout = if (s.hasHomeLayout()) HomeLayout.of(s.homeLayout) else HomeLayout.DEFAULT

    fun write(s: AugurSettings, layout: HomeLayout): AugurSettings = s.toBuilder().setHomeLayout(layout.normalized().toProto()).build()
}
