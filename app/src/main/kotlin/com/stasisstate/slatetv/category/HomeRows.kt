package com.stasisstate.slatetv.category

/** One home row: the pinned apps of a category, in the user's pinned order. */
data class HomeRow<T>(val category: AppCategory, val apps: List<T>)

/**
 * Splits the flat pinned list into rows. Rows follow [AppCategory] order and only exist when they
 * have apps; within a row apps keep their relative pinned order, so an existing dock needs no
 * rewrite to migrate.
 */
fun <T> groupIntoRows(pinned: List<T>, categoryOf: (T) -> AppCategory): List<HomeRow<T>> {
    val byCategory = pinned.groupBy(categoryOf)
    return AppCategory.entries.mapNotNull { category -> byCategory[category]?.let { HomeRow(category, it) } }
}
