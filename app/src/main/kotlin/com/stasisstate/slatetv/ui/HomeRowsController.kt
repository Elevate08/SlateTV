package com.stasisstate.slatetv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.apps.AppInfo
import com.stasisstate.slatetv.category.AppCategory
import com.stasisstate.slatetv.category.HomeRow

/**
 * The stack of category rows on home. [viewport] shows only as many as fit, so the stack never
 * grows into the clock area; the rest slide in as focus moves to them.
 */
internal class HomeRowsController(
    private val viewport: RowViewport,
    private val container: ViewGroup,
    private val newAdapter: () -> AppDockAdapter,
) {
    private class Row(val category: AppCategory, val view: View, val list: RecyclerView, val adapter: AppDockAdapter) {
        val title: TextView = view.findViewById(R.id.homeRowTitle)
        var lastIndex = 0
    }

    private val rows = mutableListOf<Row>()
    /** The row the user was last in; where Left from the pill returns. */
    private var lastRow = 0

    /** All tiles top to bottom, left to right: the order [HomeFocusKey.Dock.index] counts in. */
    val apps: List<AppInfo>
        get() = rows.flatMap { it.adapter.currentList }

    fun submit(updated: List<HomeRow<AppInfo>>) {
        val wanted = updated.map { it.category }.toSet()
        rows.filterNot { it.category in wanted }.forEach {
            container.removeView(it.view)
            rows.remove(it)
        }
        updated.forEachIndexed { position, data ->
            val row = rows.getOrNull(position)?.takeIf { it.category == data.category }
                ?: createRow(data.category).also {
                    rows.add(position, it)
                    container.addView(it.view, position)
                }
            row.adapter.submitList(data.apps)
        }
        applyWindow(focusedRow() ?: viewport.firstRow)
    }

    private fun createRow(category: AppCategory): Row {
        val view = LayoutInflater.from(container.context).inflate(R.layout.item_home_row, container, false)
        val list = view.findViewById<RecyclerView>(R.id.homeRowApps)
        val adapter = newAdapter()
        list.layoutManager = LinearLayoutManager(container.context, LinearLayoutManager.HORIZONTAL, false)
        list.adapter = adapter
        list.itemAnimator = null
        return Row(category, view, list, adapter)
    }

    fun setVisibleRows(count: Int) {
        if (count != viewport.visibleRows) applyWindow(focusedRow() ?: viewport.firstRow, count)
    }

    /** Height of one row (title and tiles) once laid out, else 0. */
    fun rowHeight(): Int = rows.firstOrNull()?.view?.height ?: 0

    private fun applyWindow(focusRow: Int, count: Int = viewport.visibleRows) {
        val first = firstVisibleRow(
            viewport.firstRow,
            focusRow.coerceIn(0, rows.lastIndex.coerceAtLeast(0)),
            count,
            rows.size,
        )
        // Arrows on the edge rows say there is more to scroll to; the bottom one, what Down opens.
        rows.forEachIndexed { i, row ->
            val more = (if (i == first && i > 0) "  ▲" else "") +
                when {
                    i == rows.lastIndex -> "  ·  ▼ All Apps"
                    i == first + count - 1 -> "  ▼"
                    else -> ""
                }
            row.title.text = row.category.title + more
        }
        viewport.showWindow(first, count)
    }

    fun rowSizes(): List<Int> = rows.map { it.adapter.itemCount }

    fun rememberedIndex(row: Int): Int = rows[row].lastIndex

    fun focusedRow(): Int? = rows.indexOfFirst { it.view.hasFocus() }.takeIf { it >= 0 }

    /** (row, index) of the tile containing [view], or null. */
    fun locate(view: View): Pair<Int, Int>? {
        rows.forEachIndexed { r, row ->
            val item = row.list.findContainingItemView(view) ?: return@forEachIndexed
            val index = row.list.getChildAdapterPosition(item)
            return if (index >= 0) r to index else null
        }
        return null
    }

    fun appAt(row: Int, index: Int): AppInfo? = rows.getOrNull(row)?.adapter?.currentList?.getOrNull(index)

    fun packagesInRowOf(packageName: String): List<String> =
        rows.map { row -> row.adapter.currentList.map { it.packageName } }.firstOrNull { packageName in it }.orEmpty()

    /** Index in [apps] of the tile at ([row], [index]). */
    fun flatIndex(row: Int, index: Int): Int = rows.take(row).sumOf { it.adapter.itemCount } + index

    /** Records the tile that just took focus and scrolls its row into the window. */
    fun onTileFocused(view: View) {
        val (row, index) = locate(view) ?: return
        rows[row].lastIndex = index
        lastRow = row
        applyWindow(row)
    }

    /** Focuses a tile, scrolling to it first. False if it isn't laid out yet (the scroll is queued). */
    fun focusTile(row: Int, index: Int): Boolean {
        val target = rows.getOrNull(row) ?: return false
        applyWindow(row)
        val view = target.list.layoutManager?.findViewByPosition(index)
        if (view?.requestFocus() == true) return true
        target.list.scrollToPosition(index)
        return false
    }

    /** Back into the rows at the tile last used. */
    fun focusLastTile(): Boolean {
        val row = lastRow.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
        val target = rows.getOrNull(row) ?: return false
        return focusTile(row, target.lastIndex.coerceIn(0, (target.adapter.itemCount - 1).coerceAtLeast(0)))
    }

    fun focusFlat(flatIndex: Int): Boolean {
        val (row, index) = positionOf(flatIndex) ?: return false
        return focusTile(row, index)
    }

    /** Like [focusTile], retrying after the next layout pass. */
    fun focusTileWhenReady(row: Int, index: Int) {
        if (!focusTile(row, index)) container.post { focusTile(row, index) }
    }

    fun focusPackage(packageName: String) {
        val flat = apps.indexOfFirst { it.packageName == packageName }
        val (row, index) = positionOf(flat) ?: return
        focusTileWhenReady(row, index)
        // A resubmitted list can rebind the tile after it took focus; assert it again.
        container.post { focusTile(row, index) }
    }

    fun setSquareIcons(square: Boolean) = rows.forEach { it.adapter.squareIcons = square }

    fun setReorderingPackage(packageName: String?) = rows.forEach { it.adapter.setReorderingPackage(packageName) }

    private fun positionOf(flatIndex: Int): Pair<Int, Int>? {
        if (flatIndex < 0) return null
        var remaining = flatIndex
        rows.forEachIndexed { r, row ->
            if (remaining < row.adapter.itemCount) return r to remaining
            remaining -= row.adapter.itemCount
        }
        return null
    }
}
