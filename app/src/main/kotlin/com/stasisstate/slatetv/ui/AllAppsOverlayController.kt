package com.stasisstate.slatetv.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.apps.AppInfo

class AllAppsOverlayController(
    private val overlayView: View,
    private val recyclerView: RecyclerView,
    private val onLaunchApp: (AppInfo) -> Unit,
    private val onAppContextAction: (AppInfo) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val adapter = GridAdapter()
    private var pinnedPackages: Set<String> = emptySet()
    private var squareIcons = false

    init {
        recyclerView.layoutManager = GridLayoutManager(overlayView.context, COLUMNS)
        recyclerView.adapter = adapter
    }

    val isVisible: Boolean
        get() = overlayView.visibility == View.VISIBLE

    fun updateApps(allApps: List<AppInfo>, pinned: Set<String>) {
        pinnedPackages = pinned
        adapter.submit(allApps)
    }

    fun setSquareIcons(square: Boolean) {
        if (squareIcons == square) return
        squareIcons = square
        adapter.notifyDataSetChanged()
    }

    fun open() {
        overlayView.visibility = View.VISIBLE
        overlayView.alpha = 0f
        overlayView.animate().alpha(1f).setDuration(150L).start()
        recyclerView.post {
            recyclerView.layoutManager?.findViewByPosition(0)?.requestFocus()
                ?: recyclerView.requestFocus()
        }
    }

    fun close() {
        if (!isVisible) return
        overlayView.visibility = View.GONE
        onClosed()
    }

    private companion object {
        const val COLUMNS = 5
    }

    private inner class GridAdapter : RecyclerView.Adapter<GridViewHolder>() {
        private val apps = mutableListOf<AppInfo>()

        fun submit(list: List<AppInfo>) {
            apps.clear()
            apps.addAll(list)
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int = if (squareIcons) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GridViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_grid_app, parent, false)
            val tile = view.findViewById<View>(R.id.gridCardTile)
            if (viewType == 1) tile.sizeAsSquareTile()
            tile.clipToRoundedRect(TILE_CORNER_RADIUS_DP)
            view.findViewById<View>(R.id.gridAppIcon).clipToRoundedRect(TILE_ICON_RADIUS_DP)
            return GridViewHolder(view)
        }

        override fun onBindViewHolder(holder: GridViewHolder, position: Int) {
            holder.bind(apps[position])
        }

        override fun getItemCount(): Int = apps.size
    }

    private inner class GridViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val banner: ImageView = itemView.findViewById(R.id.gridAppBanner)
        private val icon: ImageView = itemView.findViewById(R.id.gridAppIcon)
        private val label: TextView = itemView.findViewById(R.id.gridAppLabel)
        private val pinnedBadge: View = itemView.findViewById(R.id.gridPinnedBadge)

        fun bind(app: AppInfo) {
            label.text = app.label
            pinnedBadge.visibility = if (app.packageName in pinnedPackages) View.VISIBLE else View.GONE

            val square = itemViewType == 1
            val art = if (square) app.squareIcon else app.banner
            // A tile with no artwork keeps a backing so it still reads as a tile.
            itemView.findViewById<View>(R.id.gridCardTile)
                .setBackgroundResource(if (art == null) R.color.tile_fallback else 0)
            if (art != null) {
                banner.setImageDrawable(art)
                banner.visibility = View.VISIBLE
                icon.visibility = View.GONE
            } else {
                banner.setImageDrawable(null)
                banner.visibility = View.GONE
                icon.setImageDrawable(app.icon)
                icon.visibility = View.VISIBLE
            }

            itemView.setOnClickListener {
                close()
                onLaunchApp(app)
            }
            itemView.setOnLongClickListener {
                onAppContextAction(app)
                true
            }
            itemView.setOnKeyListener { _, keyCode, event ->
                when {
                    event.action != KeyEvent.ACTION_DOWN -> false
                    keyCode == KeyEvent.KEYCODE_MENU -> {
                        onAppContextAction(app)
                        true
                    }
                    // Up from the top row goes back home; a held Up stops there.
                    keyCode == KeyEvent.KEYCODE_DPAD_UP && bindingAdapterPosition in 0 until COLUMNS -> {
                        if (event.repeatCount == 0) close()
                        true
                    }
                    else -> false
                }
            }
            itemView.setOnFocusChangeListener { v, hasFocus ->
                val s = if (hasFocus) 1.06f else 1.0f
                v.animate().scaleX(s).scaleY(s).setDuration(110L).start()
            }
        }
    }
}
