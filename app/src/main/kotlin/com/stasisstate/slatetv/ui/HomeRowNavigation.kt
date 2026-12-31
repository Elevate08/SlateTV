package com.stasisstate.slatetv.ui

import android.view.KeyEvent

/** Where a D-pad press from a tile in the category rows goes. */
internal sealed interface RowMove {
    data class To(val row: Int, val index: Int) : RowMove

    /** Off the right end of a row, onto the action pills. */
    data object Pills : RowMove

    /** Nothing that way: swallow the key so focus search can't jump to another row. */
    data object Stay : RowMove

    /** Up from the top row: the Home Assistant row, shelf or gear. */
    data object ExitUp : RowMove

    /** Down from the last row. */
    data object LastRowDown : RowMove
}

/**
 * Pure D-pad traversal over rows of [rowSizes] tiles. Up and Down return to the tile last used in
 * the destination row ([rememberedIndex]). Null for keys that are not D-pad directions.
 */
internal fun resolveRowMove(
    rowSizes: List<Int>,
    row: Int,
    index: Int,
    keyCode: Int,
    rememberedIndex: (Int) -> Int,
): RowMove? {
    fun into(target: Int) = RowMove.To(target, rememberedIndex(target).coerceIn(0, rowSizes[target] - 1))
    return when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> if (index > 0) RowMove.To(row, index - 1) else RowMove.Stay
        KeyEvent.KEYCODE_DPAD_RIGHT -> if (index < rowSizes[row] - 1) RowMove.To(row, index + 1) else RowMove.Pills
        KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) into(row - 1) else RowMove.ExitUp
        KeyEvent.KEYCODE_DPAD_DOWN -> if (row < rowSizes.lastIndex) into(row + 1) else RowMove.LastRowDown
        else -> null
    }
}

/**
 * First row of a window showing [visibleRows] of [rowCount] rows that keeps [focusedRow] inside,
 * moving as little as possible from [currentFirst].
 */
internal fun firstVisibleRow(currentFirst: Int, focusedRow: Int, visibleRows: Int, rowCount: Int): Int =
    currentFirst
        .coerceIn((focusedRow - visibleRows + 1).coerceAtLeast(0), focusedRow.coerceAtLeast(0))
        .coerceAtMost((rowCount - visibleRows).coerceAtLeast(0))

/** Whole rows that fit in [availablePx]; never less than one. */
internal fun rowsThatFit(availablePx: Int, rowPx: Int): Int =
    if (rowPx <= 0) 1 else (availablePx / rowPx).coerceAtLeast(1)
