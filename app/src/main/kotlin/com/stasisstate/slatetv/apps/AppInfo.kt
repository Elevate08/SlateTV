package com.stasisstate.slatetv.apps

import android.content.Intent
import android.graphics.drawable.Drawable
import com.stasisstate.slatetv.category.AppCategory

data class AppInfo(
    val packageName: String,
    val label: String,
    val launchIntent: Intent,
    val banner: Drawable?,
    val icon: Drawable?,
    val isLeanback: Boolean,
    /** What the app's manifest declares, the last resort for its home row. */
    val systemCategory: AppCategory? = null,
    /** [icon] filling a square, for the small square tiles. */
    val squareIcon: Drawable? = icon,
)
