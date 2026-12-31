package com.stasisstate.slatetv.category

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads `applicationCategory` from an app's public Play Store page. The package name is the only
 * thing sent: no cookies, account or device identifier.
 */
class PlayStoreCategoryClient(
    client: OkHttpClient,
    private val baseUrl: HttpUrl = "https://play.google.com/store/apps/details".toHttpUrl(),
) {
    private val client = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(packageName: String): CategoryFetch = withContext(Dispatchers.IO) {
        val url = baseUrl.newBuilder()
            .addQueryParameter("id", packageName)
            .addQueryParameter("hl", "en_US")
            .addQueryParameter("gl", "US")
            .build()
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when {
                    response.code == 404 -> CategoryFetch.Missing
                    !response.isSuccessful -> CategoryFetch.ServerError
                    else -> {
                        val page = response.body?.source()?.let { source ->
                            source.request(MAX_PAGE_BYTES)
                            source.buffer.readUtf8()
                        }.orEmpty()
                        parsePlayCategory(page)?.let { CategoryFetch.Found(it) } ?: CategoryFetch.Missing
                    }
                }
            }
        } catch (_: IOException) {
            CategoryFetch.Unreachable
        }
    }

    private companion object {
        const val MAX_PAGE_BYTES = 4L * 1024 * 1024
    }
}

private val APPLICATION_CATEGORY = Regex("\"applicationCategory\"\\s*:\\s*\"([A-Z_]+)\"")

internal fun parsePlayCategory(page: String): AppCategory? =
    APPLICATION_CATEGORY.find(page)?.let { AppCategory.fromPlay(it.groupValues[1]) }
