package com.stasisstate.slatetv.wallpaper

import android.content.Context
import java.io.File
import java.security.KeyStore

/**
 * One-time cleanup of the removed photo-server background source: saved server and encrypted keys,
 * the KeyStore alias that encrypted them, and downloaded photos. Call off the main thread.
 */
internal fun purgeRemovedPhotoServer(context: Context) {
    context.deleteSharedPreferences("slatetv_connector_immich")
    File(context.cacheDir, "connector_immich_media").deleteRecursively()
    runCatching {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias("slatetv_connector_immich_v1")) store.deleteEntry("slatetv_connector_immich_v1")
    }
}
