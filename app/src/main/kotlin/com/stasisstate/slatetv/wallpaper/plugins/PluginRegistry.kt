package com.stasisstate.slatetv.wallpaper.plugins

import android.content.Context
import com.stasisstate.slatetv.plugin.api.BackgroundPlugin

/**
 * Unified registry of built-in background providers (Ambient Slate, Local Photos, Slate Collection).
 * Unknown saved IDs fall back to Ambient Slate.
 */
class PluginRegistry(
    @Suppress("UNUSED_PARAMETER") context: Context? = null,
    val ambientPlugin: BackgroundPlugin = AmbientSlatePlugin(),
    private val localPlugin: BackgroundPlugin? = null,
    private val extraBuiltInPlugins: List<BackgroundPlugin> = emptyList()
) {
    private val builtInPlugins: List<BackgroundPlugin> = (
        listOfNotNull(ambientPlugin, localPlugin) + extraBuiltInPlugins
        ).distinctBy { it.metadata.id }

    fun getAllPlugins(): List<BackgroundPlugin> = builtInPlugins

    fun getPluginById(id: String): BackgroundPlugin {
        return getAllPlugins().firstOrNull { it.metadata.id == id } ?: ambientPlugin
    }
}
