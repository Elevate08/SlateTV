package com.stasisstate.slatetv.wallpaper.plugins

import com.stasisstate.slatetv.plugin.api.BackgroundMedia
import com.stasisstate.slatetv.plugin.api.BackgroundPlugin
import com.stasisstate.slatetv.plugin.api.PluginMetadata
import com.stasisstate.slatetv.plugin.api.PluginRequestContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Zero-network collection of curated 1920x1080 wallpapers bundled in the APK
 * (`assets/wallpapers/<id>.webp`, served as `asset://wallpapers/<id>.webp`).
 *
 * Shows the wallpaper named by [selectedId], or, when that names none, cycles through every one in order. The starting point is random so a launcher
 * process restart does not always open on the same image.
 */
class SlateCollectionPlugin(
    private val selectedId: () -> String = { "" },
) : BackgroundPlugin {

    constructor(startIndex: Int) : this() {
        index.set(startIndex)
    }

    private val index = AtomicInteger(Random.nextInt(WALLPAPERS.size))

    override val metadata: PluginMetadata = PluginMetadata(
        id = PLUGIN_ID,
        name = "Slate Collection",
        description = "Curated wallpapers built into SlateTV (instant, offline)",
        version = "1.0.0",
        isExternal = false,
        supportsNext = true,
    )

    override suspend fun fetchNext(request: PluginRequestContext): BackgroundMedia {
        val selected = selectedId()
        val wallpaper = WALLPAPERS.firstOrNull { it.id == selected }
            ?: WALLPAPERS[Math.floorMod(index.getAndIncrement(), WALLPAPERS.size)]
        return BackgroundMedia(
            id = "collection:${wallpaper.id}",
            imageUri = wallpaper.uri,
            title = wallpaper.name,
            subtitle = wallpaper.name,
            width = WIDTH,
            height = HEIGHT,
        )
    }

    /** Bundled assets decode instantly; prefetching would only advance the cursor and skip wallpapers. */
    override suspend fun prefetch(request: PluginRequestContext, count: Int): List<BackgroundMedia> = emptyList()

    data class Wallpaper(val id: String, val name: String) {
        val assetPath: String get() = "$ASSET_DIR/$id.webp"
        val uri: String get() = "asset://$assetPath"
    }

    companion object {
        const val PLUGIN_ID = "builtin.collection"
        const val ASSET_DIR = "wallpapers"
        private const val WIDTH = 1920
        private const val HEIGHT = 1080

        val WALLPAPERS: List<Wallpaper> = listOf(
            Wallpaper("dawn-mesh", "Dawn Mesh"),
            Wallpaper("deep-ocean", "Deep Ocean"),
            Wallpaper("layered-peaks", "Layered Peaks"),
            Wallpaper("ink-hills", "Ink Hills"),
            Wallpaper("bauhaus", "Bauhaus"),
            Wallpaper("concrete", "Concrete"),
            Wallpaper("aurora", "Aurora"),
            Wallpaper("dunes", "Dunes"),
            Wallpaper("misty-forest", "Misty Forest"),
            Wallpaper("liquid-glass", "Liquid Glass"),
            Wallpaper("paper-waves", "Paper Waves"),
            Wallpaper("retro-horizon", "Retro Horizon"),
            Wallpaper("botanical-line", "Botanical Line"),
            Wallpaper("long-exposure-sea", "Long Exposure Sea"),
            Wallpaper("distant-planet", "Distant Planet"),
            Wallpaper("scandi-shapes", "Scandi Shapes"),
            Wallpaper("topo-lines", "Topo Lines"),
            Wallpaper("low-poly", "Low Poly"),
            Wallpaper("watercolor-wash", "Watercolor Wash"),
            Wallpaper("art-deco", "Art Deco"),
        )
    }
}
