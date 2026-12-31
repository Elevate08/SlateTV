package com.stasisstate.slatetv.category

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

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

    /** Cancelling the caller cancels the request, whether it is queued or already sent. */
    suspend fun fetch(packageName: String): CategoryFetch {
        val url = baseUrl.newBuilder()
            .addQueryParameter("id", packageName)
            .addQueryParameter("hl", "en_US")
            .addQueryParameter("gl", "US")
            .build()
        val call = client.newCall(Request.Builder().url(url).build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(CategoryFetch.Unreachable)
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(
                        try {
                            response.use(::read)
                        } catch (_: IOException) {
                            CategoryFetch.Unreachable
                        },
                    )
                }
            })
        }
    }

    private fun read(response: Response): CategoryFetch = when {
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

    private companion object {
        const val MAX_PAGE_BYTES = 4L * 1024 * 1024
    }
}

private val APPLICATION_CATEGORY = Regex("\"applicationCategory\"\\s*:\\s*\"([A-Z_]+)\"")

internal fun parsePlayCategory(page: String): AppCategory? =
    APPLICATION_CATEGORY.find(page)?.let { AppCategory.fromPlay(it.groupValues[1]) }
