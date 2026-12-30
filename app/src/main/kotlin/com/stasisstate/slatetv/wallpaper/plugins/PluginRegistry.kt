package com.stasisstate.slatetv.wallpaper.plugins

import android.content.Context
import com.stasisstate.slatetv.plugin.api.BackgroundPlugin

/**
 * Unified registry of built-in background providers (Ambient Slate, Local Photos, Slate Collection, Immich Photos).
 * Unknown saved IDs fall back to Ambient Slate.
 */
class PluginRegistry(
    @Suppress("UNUSED_PARAMETER") context: Context? = null,
    val ambientPlugin: BackgroundPlugin = AmbientSlatePlugin(),
    private val localPlugin: BackgroundPlugin? = null,
    private val extraBuiltInPlugins: List<BackgroundPlugin> = emptyList(),
    private val legacyBuiltInAliases: Map<String, String> = emptyMap(),
) {
    private val builtInPlugins: List<BackgroundPlugin> = (
        listOfNotNull(ambientPlugin, localPlugin) + extraBuiltInPlugins
        ).distinctBy { it.metadata.id }

    fun getAllPlugins(): List<BackgroundPlugin> = builtInPlugins

    fun getPluginById(id: String): BackgroundPlugin {
        val all = getAllPlugins()
        all.firstOrNull { it.metadata.id == id }?.let { return it }
        legacyBuiltInAliases[id]?.let { mapped ->
            all.firstOrNull { it.metadata.id == mapped }?.let { return it }
        }
        if (id.startsWith("ext:")) {
            val legacyPkg = id.removePrefix("ext:").substringBefore("/")
            legacyBuiltInAliases[legacyPkg]?.let { mapped ->
                all.firstOrNull { it.metadata.id == mapped }?.let { return it }
            }
        }
        return ambientPlugin
    }
}
