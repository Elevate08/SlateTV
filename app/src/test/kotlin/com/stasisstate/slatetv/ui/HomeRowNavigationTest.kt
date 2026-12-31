package com.stasisstate.slatetv.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeRowNavigationTest {
    private val sizes = listOf(3, 1, 4)
    private val remembered = mapOf(0 to 2, 2 to 3)

    private fun move(row: Int, index: Int, key: Int) =
        resolveRowMove(sizes, row, index, key) { remembered[it] ?: 0 }

    @Test
    fun upAndDownReturnToTheTileLastUsedInThatRow() {
        assertEquals(RowMove.To(1, 0), move(0, 2, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(RowMove.To(2, 3), move(1, 0, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(RowMove.To(0, 2), move(1, 0, KeyEvent.KEYCODE_DPAD_UP))
    }

    @Test
    fun aRememberedPositionPastTheEndIsClamped() {
        assertEquals(RowMove.To(1, 0), resolveRowMove(sizes, 0, 0, KeyEvent.KEYCODE_DPAD_DOWN) { 9 })
    }

    @Test
    fun leavingTheStack() {
        assertEquals(RowMove.ExitUp, move(0, 1, KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(RowMove.LastRowDown, move(2, 1, KeyEvent.KEYCODE_DPAD_DOWN))
    }

    @Test
    fun leftAndRightStayInTheRow() {
        assertEquals(RowMove.To(2, 2), move(2, 1, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(RowMove.To(2, 0), move(2, 1, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(RowMove.Stay, move(2, 0, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(RowMove.Pills, move(1, 0, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertNull(move(0, 0, KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun theWindowScrollsOnlyAsFarAsNeeded() {
        assertEquals(0, firstVisibleRow(currentFirst = 0, focusedRow = 1, visibleRows = 2, rowCount = 5))
        assertEquals(1, firstVisibleRow(0, 2, 2, 5))
        assertEquals(1, firstVisibleRow(1, 1, 2, 5))
        assertEquals(0, firstVisibleRow(1, 0, 2, 5))
        // Rows removed, or room for more: never leave blank space at the bottom.
        assertEquals(1, firstVisibleRow(3, 2, 2, 3))
        assertEquals(0, firstVisibleRow(2, 2, 4, 3))
        assertEquals(0, firstVisibleRow(0, 0, 1, 0))
    }

    @Test
    fun atLeastOneRowAlwaysShows() {
        assertEquals(3, rowsThatFit(availablePx = 350, rowPx = 110))
        assertEquals(1, rowsThatFit(40, 110))
        assertEquals(1, rowsThatFit(-200, 110))
        assertEquals(1, rowsThatFit(500, 0))
    }
}
