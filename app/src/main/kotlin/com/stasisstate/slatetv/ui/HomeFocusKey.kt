package com.stasisstate.slatetv.ui

/**
 * A stable identity for a focusable home-screen item. View references go stale whenever a list
 * is resubmitted or the activity is recreated, so focus memory is kept as one of these keys and
 * resolved back to a view after layout.
 */
internal sealed interface HomeFocusKey {
    /** A dock tile; [index] is its adapter position when focused, used if the app disappears. */
    data class Dock(val packageName: String, val index: Int) : HomeFocusKey

    /** One of the action pills to the right of the dock. */
    data class Pill(val id: String) : HomeFocusKey

    /** The Settings gear at the top right. */
    data object SettingsGear : HomeFocusKey

    /** A card in the home shelf row. */
    data class ShelfCard(val shelfId: String, val cardId: String, val index: Int) : HomeFocusKey

    /** A shelf header action (Full Guide / Next Shelf). */
    data class ShelfAction(val shelfId: String, val action: String) : HomeFocusKey

    /** A Home Assistant control tile. */
    data class HaTile(val entityId: String, val index: Int) : HomeFocusKey

    /** True when both keys name the same item, ignoring the remembered position. */
    fun sameItem(other: HomeFocusKey?): Boolean = when (this) {
        is Dock -> other is Dock && other.packageName == packageName
        is Pill -> other == this
        SettingsGear -> other == this
        is ShelfCard -> other is ShelfCard && other.shelfId == shelfId && other.cardId == cardId
        is ShelfAction -> other == this
        is HaTile -> other is HaTile && other.entityId == entityId
    }

    /** Lossless, delimiter-free form for `Bundle.putStringArrayList`. */
    fun encode(): ArrayList<String> = arrayListOf<String>().apply {
        when (val key = this@HomeFocusKey) {
            is Dock -> addAll(listOf(DOCK, key.packageName, key.index.toString()))
            is Pill -> addAll(listOf(PILL, key.id))
            SettingsGear -> add(SETTINGS_GEAR)
            is ShelfCard -> addAll(listOf(SHELF_CARD, key.shelfId, key.cardId, key.index.toString()))
            is ShelfAction -> addAll(listOf(SHELF_ACTION, key.shelfId, key.action))
            is HaTile -> addAll(listOf(HA_TILE, key.entityId, key.index.toString()))
        }
    }

    companion object {
        const val PILL_NEXT_PHOTO = "nextPhoto"
        const val SHELF_ACTION_GUIDE = "guide"
        const val SHELF_ACTION_NEXT = "next"

        private const val DOCK = "dock"
        private const val PILL = "pill"
        private const val SETTINGS_GEAR = "settingsGear"
        private const val SHELF_CARD = "shelfCard"
        private const val SHELF_ACTION = "shelfAction"
        private const val HA_TILE = "haTile"

        fun decode(parts: List<String>?): HomeFocusKey? {
            if (parts.isNullOrEmpty()) return null
            fun index(i: Int) = parts.getOrNull(i)?.toIntOrNull()?.takeIf { it >= 0 }
            return when (parts[0]) {
                DOCK -> if (parts.size == 3) index(2)?.let { Dock(parts[1], it) } else null
                PILL -> if (parts.size == 2) Pill(parts[1]) else null
                SETTINGS_GEAR -> if (parts.size == 1) SettingsGear else null
                SHELF_CARD -> if (parts.size == 4) index(3)?.let { ShelfCard(parts[1], parts[2], it) } else null
                SHELF_ACTION -> if (parts.size == 3) ShelfAction(parts[1], parts[2]) else null
                HA_TILE -> if (parts.size == 3) index(2)?.let { HaTile(parts[1], it) } else null
                else -> null
            }
        }
    }
}

/**
 * Index to focus in a list of [ids] for an item remembered as [id] at [rememberedIndex]: the
 * item's current index if it still exists, otherwise the nearest surviving position. Null when
 * the list is empty.
 */
internal fun resolveListIndex(ids: List<String>, id: String, rememberedIndex: Int): Int? {
    if (ids.isEmpty()) return null
    val current = ids.indexOf(id)
    return if (current >= 0) current else rememberedIndex.coerceIn(0, ids.lastIndex)
}

/** Where focus lands in the dock row when restoring [key] (or when nothing better is known). */
internal sealed interface DockRowTarget {
    data class Item(val index: Int) : DockRowTarget
    data class Pill(val id: String) : DockRowTarget
}

/**
 * Resolves a dock-row focus target: the remembered Next Photo pill stays on it; a remembered dock
 * app goes to its current position or the nearest surviving one; anything else, including a pill
 * that no longer exists, goes to the first dock item. An empty dock leaves only the pill.
 */
internal fun resolveDockRowTarget(dockPackages: List<String>, key: HomeFocusKey?): DockRowTarget {
    val nextPhoto = DockRowTarget.Pill(HomeFocusKey.PILL_NEXT_PHOTO)
    if (key == HomeFocusKey.Pill(HomeFocusKey.PILL_NEXT_PHOTO)) return nextPhoto
    val index = when (key) {
        is HomeFocusKey.Dock -> resolveListIndex(dockPackages, key.packageName, key.index)
        else -> if (dockPackages.isEmpty()) null else 0
    }
    return index?.let { DockRowTarget.Item(it) } ?: nextPhoto
}
