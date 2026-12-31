package com.stasisstate.slatetv.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * Shows a window of [visibleRows] rows of its single child, a vertical stack. Every row stays laid
 * out (so it can take focus at once); those outside the window are transparent and the stack
 * slides to bring them in. Nothing is clipped, so focused tiles can still grow past the edges.
 */
class RowViewport @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {

    var visibleRows = 1
        private set
    var firstRow = 0
        private set

    private val stack: ViewGroup?
        get() = getChildAt(0) as? ViewGroup

    fun showWindow(first: Int, count: Int) {
        val moved = first != firstRow
        val resized = count != visibleRows
        firstRow = first
        visibleRows = count
        if (resized) requestLayout()
        apply(animate = moved)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = stack ?: return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val width = MeasureSpec.getSize(widthMeasureSpec)
        rows.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val height = (0 until minOf(visibleRows, rows.childCount)).sumOf { rows.getChildAt(it).measuredHeight }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val rows = stack ?: return
        rows.layout(0, 0, rows.measuredWidth, rows.measuredHeight)
        apply(animate = false)
    }

    private fun apply(animate: Boolean) {
        val rows = stack ?: return
        var offset = 0
        for (i in 0 until rows.childCount) {
            val row: View = rows.getChildAt(i)
            row.alpha = if (i >= firstRow && i < firstRow + visibleRows) 1f else 0f
            if (i < firstRow) offset += row.measuredHeight
        }
        if (animate) {
            rows.animate().translationY(-offset.toFloat()).setDuration(160L).start()
        } else {
            rows.animate().cancel()
            rows.translationY = -offset.toFloat()
        }
    }
}
