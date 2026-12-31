package com.stasisstate.slatetv.category

import com.stasisstate.slatetv.apps.DockStorage
import java.util.concurrent.ConcurrentHashMap

/** Outcome of asking the Play Store about one package. */
sealed interface CategoryFetch {
    data class Found(val category: AppCategory) : CategoryFetch

    /** The store answered and has no category for this package (not listed, or none on the page). */
    data object Missing : CategoryFetch

    /** The store refused or errored; worth asking again later, but not soon. */
    data object ServerError : CategoryFetch

    /** The request never got an answer (offline, timeout). */
    data object Unreachable : CategoryFetch
}

/**
 * Picks an app's home row: the user's choice, then the built-in list, then a cached Play Store
 * answer, then what the system declares, then [AppCategory.OTHER]. [fetch] is only called from
 * [lookup], never from [categoryOf], so drawing home does not wait on the network.
 * Nothing is fetched while [enabled] is false.
 */
class CategoryResolver(
    private val overrides: DockStorage,
    private val cache: DockStorage,
    private val fetch: suspend (String) -> CategoryFetch,
    private val clock: () -> Long = System::currentTimeMillis,
    private val builtIn: Map<String, AppCategory> = BUILT_IN_CATEGORIES,
    private val enabled: () -> Boolean = { true },
) {
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    /** Offline failures, kept in memory only so a restart or a returning network retries. */
    private val unreachableUntil = ConcurrentHashMap<String, Long>()

    fun categoryOf(packageName: String, systemCategory: AppCategory?): AppCategory =
        overrideFor(packageName)
            ?: builtIn[packageName]
            ?: cached(packageName)?.category
            ?: systemCategory
            ?: AppCategory.OTHER

    fun overrideFor(packageName: String): AppCategory? =
        AppCategory.fromName(overrides.getString(OVERRIDE_PREFIX + packageName, null))

    /** Null returns the app to automatic. */
    fun setOverride(packageName: String, category: AppCategory?) {
        overrides.putString(OVERRIDE_PREFIX + packageName, category?.name.orEmpty())
    }

    fun needsLookup(packageName: String): Boolean {
        if (!enabled()) return false
        if (packageName in builtIn || overrideFor(packageName) != null || packageName in inFlight) return false
        if ((unreachableUntil[packageName] ?: 0L) > clock()) return false
        return cached(packageName) == null
    }

    fun onNetworkRestored() = unreachableUntil.clear()

    /** Asks the store and caches the answer. True when a category was found. */
    suspend fun lookup(packageName: String): Boolean {
        if (!needsLookup(packageName) || !inFlight.add(packageName)) return false
        try {
            val now = clock()
            when (val result = fetch(packageName)) {
                is CategoryFetch.Found -> {
                    store(packageName, result.category, expiresAt = Long.MAX_VALUE)
                    return true
                }
                CategoryFetch.Missing -> store(packageName, null, now + MISSING_TTL_MS)
                CategoryFetch.ServerError -> store(packageName, null, now + SERVER_ERROR_TTL_MS)
                CategoryFetch.Unreachable -> unreachableUntil[packageName] = now + UNREACHABLE_TTL_MS
            }
            return false
        } finally {
            inFlight.remove(packageName)
        }
    }

    private data class Entry(val category: AppCategory?)

    /** The unexpired cached answer, `category == null` for a remembered miss. */
    private fun cached(packageName: String): Entry? {
        val parts = cache.getString(packageName, null)?.split('|') ?: return null
        val expiresAt = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return if (expiresAt > clock()) Entry(AppCategory.fromName(parts[0])) else null
    }

    private fun store(packageName: String, category: AppCategory?, expiresAt: Long) {
        cache.putString(packageName, "${category?.name.orEmpty()}|$expiresAt")
    }

    companion object {
        private const val OVERRIDE_PREFIX = "category_override:"
        const val MISSING_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val SERVER_ERROR_TTL_MS = 6L * 60 * 60 * 1000
        const val UNREACHABLE_TTL_MS = 5L * 60 * 1000
    }
}
