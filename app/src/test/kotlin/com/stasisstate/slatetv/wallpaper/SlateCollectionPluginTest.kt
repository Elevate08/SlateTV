package com.stasisstate.slatetv.wallpaper

import com.stasisstate.slatetv.plugin.api.PluginRequestContext
import com.stasisstate.slatetv.settings.LauncherPreferences
import com.stasisstate.slatetv.settings.LauncherSettings
import com.stasisstate.slatetv.wallpaper.plugins.AmbientSlatePlugin
import com.stasisstate.slatetv.wallpaper.plugins.PluginRegistry
import com.stasisstate.slatetv.wallpaper.plugins.SlateCollectionPlugin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SlateCollectionPluginTest {

    private val wallpapers = SlateCollectionPlugin.WALLPAPERS
    private val request = PluginRequestContext()

    @Test
    fun `cycles through every wallpaper in order and wraps around`() = runTest {
        val plugin = SlateCollectionPlugin(startIndex = 0)
        val served = (0 until wallpapers.size * 2).map { plugin.fetchNext(request) }

        assertEquals(wallpapers.map { it.uri } + wallpapers.map { it.uri }, served.map { it.imageUri })
        assertEquals(wallpapers.size, served.map { it.id }.toSet().size)
        served.forEach {
            assertFalse("ids must not contain the cache-key separator", it.id.contains('|'))
            assertTrue(it.id.startsWith("collection:"))
            assertEquals(1920, it.width)
            assertEquals(1080, it.height)
        }
        assertEquals("Dawn Mesh", served.first().subtitle)
    }

    @Test
    fun `honours start index including out of range values`() = runTest {
        assertEquals(wallpapers[5].uri, SlateCollectionPlugin(startIndex = 5).fetchNext(request).imageUri)
        assertEquals(wallpapers[2].uri, SlateCollectionPlugin(startIndex = wallpapers.size + 2).fetchNext(request).imageUri)
        assertEquals(wallpapers.last().uri, SlateCollectionPlugin(startIndex = -1).fetchNext(request).imageUri)
    }

    @Test
    fun `a selected wallpaper stays put and clearing it cycles again`() = runTest {
        var selected = "aurora"
        val plugin = SlateCollectionPlugin { selected }
        repeat(3) { assertEquals("collection:aurora", plugin.fetchNext(request).id) }
        selected = ""
        assertTrue(plugin.fetchNext(request).id != plugin.fetchNext(request).id)
    }

    @Test
    fun `only a known wallpaper on the collection counts as fixed`() {
        val collection = SlateCollectionPlugin.PLUGIN_ID
        assertTrue(LauncherSettings(activePluginId = collection, wallpaperId = "aurora").isWallpaperFixed)
        assertFalse(LauncherSettings(activePluginId = collection).isWallpaperFixed)
        assertFalse(LauncherSettings(activePluginId = collection, wallpaperId = "gone").isWallpaperFixed)
        assertFalse(LauncherSettings(wallpaperId = "aurora").isWallpaperFixed)
    }

    @Test
    fun `prefetch never advances the cursor`() = runTest {
        val plugin = SlateCollectionPlugin(startIndex = 0)
        assertTrue(plugin.prefetch(request, count = 2).isEmpty())
        assertEquals(wallpapers[0].uri, plugin.fetchNext(request).imageUri)
        assertEquals(wallpapers[1].uri, plugin.fetchNext(request).imageUri)
    }

    @Test
    fun `metadata is offline built-in with next support`() {
        val meta = SlateCollectionPlugin().metadata
        assertEquals("builtin.collection", meta.id)
        assertEquals("Slate Collection", meta.name)
        assertFalse(meta.isExternal)
        assertTrue(meta.supportsNext)
    }

    @Test
    fun `registry lists the collection while ambient stays the fallback`() {
        val registry = PluginRegistry(context = null, extraBuiltInPlugins = listOf(SlateCollectionPlugin()))
        val ids = registry.getAllPlugins().map { it.metadata.id }
        assertEquals(listOf(AmbientSlatePlugin.PLUGIN_ID, SlateCollectionPlugin.PLUGIN_ID), ids)
        assertEquals(SlateCollectionPlugin.PLUGIN_ID, registry.getPluginById(SlateCollectionPlugin.PLUGIN_ID).metadata.id)
        assertEquals(AmbientSlatePlugin.PLUGIN_ID, registry.getPluginById("missing").metadata.id)
        assertEquals(AmbientSlatePlugin.PLUGIN_ID, registry.ambientPlugin.metadata.id)
    }

    @Test
    fun `every wallpaper has a bundled asset and no asset is orphaned`() {
        val dir = File("src/main/assets/${SlateCollectionPlugin.ASSET_DIR}")
        assertTrue("missing ${dir.absolutePath}", dir.isDirectory)
        wallpapers.forEach { wallpaper ->
            val file = File("src/main/assets/${wallpaper.assetPath}")
            assertTrue("missing asset for ${wallpaper.id}", file.isFile && file.length() > 0)
            val header = file.readBytes().copyOfRange(0, 12)
            assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(header, 8, 4, Charsets.US_ASCII))
        }
        val bundled = dir.listFiles().orEmpty().map { it.name }.toSet()
        assertEquals(wallpapers.map { "${it.id}.webp" }.toSet(), bundled)
        assertEquals(20, wallpapers.size)
    }

    @Test
    fun `asset uris parse only inside the wallpapers directory`() {
        wallpapers.forEach { assertEquals(it.assetPath, BitmapLoader.parseAssetUri(it.uri)) }
        assertEquals("wallpapers/a.webp", BitmapLoader.parseAssetUri("asset://wallpapers/a.webp"))
        listOf(
            "asset://wallpapers/../slatetv/bundled_catalog.json",
            "asset://wallpapers/sub/a.webp",
            "asset://wallpapers/..",
            "asset://wallpapers/.hidden",
            "asset://wallpapers/",
            "asset://slatetv/bundled_catalog.json",
            "asset:///wallpapers/a.webp",
            "asset://wallpapers/a.webp?x=1",
            "file:///android_asset/wallpapers/a.webp",
            "https://example.com/wallpapers/a.webp",
            "ambient://#000000,#111111",
        ).forEach { assertNull(it, BitmapLoader.parseAssetUri(it)) }
    }

    @Test
    fun `asset uris are not treated as local files`() {
        assertNull(BitmapLoader.parseLocalFileUri(wallpapers.first().uri))
    }

    @Test
    fun `fresh installs default to the collection and upgrades keep ambient`() {
        assertEquals(SlateCollectionPlugin.PLUGIN_ID, LauncherPreferences.initialActivePluginId(isFreshInstall = true))
        assertEquals(AmbientSlatePlugin.PLUGIN_ID, LauncherPreferences.initialActivePluginId(isFreshInstall = false))
    }
}
