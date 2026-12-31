package com.stasisstate.slatetv.ui

import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider

/**
 * Clips [this] view's content to a rounded rectangle of [radiusDp].
 *
 * Done in code (outline + clipToOutline) rather than the `android:clipToOutline`
 * XML attribute, which is only honored from API 31.
 */
fun View.clipToRoundedRect(radiusDp: Float) {
    val radiusPx = radiusDp * resources.displayMetrics.density
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    clipToOutline = true
}

/** App tile corner radius (fg_app_tile). */
const val TILE_CORNER_RADIUS_DP = 14f

/** Corner radius for app icons shown beside a title inside a rectangle tile. */
const val TILE_ICON_RADIUS_DP = 9f

/** Side of a square app tile. */
const val SQUARE_TILE_DP = 72

/** Resizes an app tile to the small square shape. */
fun View.sizeAsSquareTile() {
    val side = (SQUARE_TILE_DP * resources.displayMetrics.density).toInt()
    layoutParams = layoutParams.apply {
        width = side
        height = side
    }
}
