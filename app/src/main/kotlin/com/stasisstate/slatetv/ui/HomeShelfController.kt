package com.stasisstate.slatetv.ui

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.stasisstate.slatetv.R
import com.stasisstate.slatetv.shelf.HomeShelf
import com.stasisstate.slatetv.shelf.launchPluginActivity
import com.stasisstate.slatetv.shelf.launchShelfCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Outcome of trying to put focus on the first shelf card. */
internal enum class ShelfCardFocus {
    /** Card 0 took focus immediately. */
    FOCUSED,

    /** Card 0 isn't laid out yet but the shelf has cards: consume the key and retry after layout. */
    PENDING,

    /** Nothing to focus (hidden shelf or no cards): let the key fall through. */
    UNAVAILABLE,
}

internal fun resolveCardFocus(focusedNow: Boolean, visible: Boolean, hasCards: Boolean): ShelfCardFocus = when {
    focusedNow -> ShelfCardFocus.FOCUSED
    visible && hasCards -> ShelfCardFocus.PENDING
    else -> ShelfCardFocus.UNAVAILABLE
}

/** True when the D-pad event is consumed by the shelf (focus moved, or a card focus is pending). */
internal fun shelfEntryConsumed(visible: Boolean, focusCard: () -> ShelfCardFocus, focusHeader: () -> Boolean): Boolean =
    visible && (focusCard() != ShelfCardFocus.UNAVAILABLE || focusHeader())

/**
 * Pure vertical-traversal decision. Returns true when the shelf consumed the key; false when
 * traversal exits the shelf (Up -> Gallery Mode, Down -> Dock).
 */
internal fun shelfVerticalConsumed(
    keyCode: Int,
    inHeader: Boolean,
    focusCard: () -> ShelfCardFocus,
    focusHeader: () -> Boolean,
): Boolean = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_UP -> if (inHeader) false else focusHeader()
    KeyEvent.KEYCODE_DPAD_DOWN -> inHeader && focusCard() != ShelfCardFocus.UNAVAILABLE
    else -> false
}

internal class HomeShelfController(
    private val container: ViewGroup,
    scope: CoroutineScope,
    client: OkHttpClient,
) {
    private val context = container.context
    private val title = container.findViewById<TextView>(R.id.homeShelfTitle)
    private val next = container.findViewById<View>(R.id.nextShelf)
    private val guide = container.findViewById<View>(R.id.fullShelfGuide)
    private val cards = container.findViewById<RecyclerView>(R.id.homeShelfCards)
    private var shelves = emptyList<HomeShelf>()
    private var selected: HomeShelf? = null
    /** Adapter position waiting to take focus once laid out, or null. */
    private var pendingCardIndex: Int? = null
    private var launchJob: Job? = null
    private val adapter = HomeShelfAdapter(context, scope, client) { card ->
        if (selected?.data?.items?.contains(card) == true) {
            launchJob?.cancel()
            launchJob = scope.launch { launchShelfCard(context, card) }
        }
    }

    init {
        cards.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        cards.adapter = adapter
        cards.itemAnimator = null
        cards.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                if (pendingCardIndex != null) cards.post { retryPendingCardFocus() }
            }

            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
        next.setOnClickListener {
            if (shelves.size < 2) return@setOnClickListener
            val index = shelves.indexOf(selected)
            show(shelves[(index + 1) % shelves.size])
        }
    }

    fun render(updated: List<HomeShelf>) {
        shelves = updated
        next.visibility = if (shelves.size > 1) View.VISIBLE else View.GONE
        show(updated.firstOrNull { it.plugin.id == selected?.plugin?.id } ?: updated.firstOrNull())
    }

    private fun show(shelf: HomeShelf?) {
        if (selected?.plugin?.id != shelf?.plugin?.id) cards.scrollToPosition(0)
        selected = shelf
        container.visibility = if (shelf == null) View.GONE else View.VISIBLE
        if (shelf == null || shelf.data.items.isEmpty()) pendingCardIndex = null
        adapter.submitList(shelf?.data?.items.orEmpty()) {
            if (pendingCardIndex != null && container.visibility == View.VISIBLE) cards.post { retryPendingCardFocus() }
        }
        title.text = shelf?.data?.shelfTitle
        val activity = shelf?.data?.guideActivityClassName
        guide.visibility = if (activity == null) View.GONE else View.VISIBLE
        guide.setOnClickListener {
            if (shelf != null && activity != null) launchPluginActivity(context, shelf.plugin.packageName, activity)
        }
    }

    fun hasFocus() = container.hasFocus()

    fun moveHorizontal(keyCode: Int): Boolean {
        val focus = container.findFocus()
        val firstCard = cards.layoutManager?.findViewByPosition(0)
        return when {
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT && focus === firstCard ->
                focusHeaderAction()
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT && focus === guide && next.visibility == View.VISIBLE ->
                next.requestFocus()
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && focus === next && guide.visibility == View.VISIBLE ->
                guide.requestFocus()
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && (focus === next || focus === guide) ->
                focusFirstCard() != ShelfCardFocus.UNAVAILABLE
            else -> false
        }
    }

    /**
     * Handles vertical D-pad traversal between the shelf card strip and shelf header actions
     * (Full Guide / Next Shelf). Returns false when traversal exits the shelf (Up -> Gallery Mode,
     * Down -> Dock).
     */
    fun moveVertical(keyCode: Int): Boolean {
        val focus = container.findFocus() ?: return false
        val inHeader = focus === guide || focus === next
        return shelfVerticalConsumed(keyCode, inHeader, ::focusFirstCard, ::focusHeaderAction)
    }

    fun requestFocus(): Boolean =
        shelfEntryConsumed(container.visibility == View.VISIBLE, ::focusFirstCard, ::focusHeaderAction)

    /** Drops any deferred first-card focus (focus moved elsewhere: overlay, Gallery Mode, dock). */
    fun clearPendingFocus() {
        pendingCardIndex = null
        launchJob?.cancel()
    }

    /** Stable key for [view] if it is a focusable item of this shelf, else null. */
    fun focusKeyFor(view: View): HomeFocusKey? {
        val shelfId = selected?.plugin?.id ?: return null
        if (view === guide) return HomeFocusKey.ShelfAction(shelfId, HomeFocusKey.SHELF_ACTION_GUIDE)
        if (view === next) return HomeFocusKey.ShelfAction(shelfId, HomeFocusKey.SHELF_ACTION_NEXT)
        val item = cards.findContainingItemView(view) ?: return null
        val position = cards.getChildAdapterPosition(item)
        val card = adapter.currentList.getOrNull(position) ?: return null
        return HomeFocusKey.ShelfCard(shelfId, card.id, position)
    }

    /**
     * Re-focuses a remembered shelf item, switching back to its shelf if another one is showing.
     * A card that no longer exists falls back to the nearest card of the same shelf. UNAVAILABLE
     * when the shelf is hidden or gone.
     */
    fun restoreFocus(key: HomeFocusKey): ShelfCardFocus {
        val shelfId = when (key) {
            is HomeFocusKey.ShelfCard -> key.shelfId
            is HomeFocusKey.ShelfAction -> key.shelfId
            else -> return ShelfCardFocus.UNAVAILABLE
        }
        val target = shelves.firstOrNull { it.plugin.id == shelfId } ?: return ShelfCardFocus.UNAVAILABLE
        if (selected?.plugin?.id != shelfId) show(target)
        if (container.visibility != View.VISIBLE) return ShelfCardFocus.UNAVAILABLE
        if (key is HomeFocusKey.ShelfAction) {
            val action = if (key.action == HomeFocusKey.SHELF_ACTION_GUIDE) guide else next
            if (action.visibility == View.VISIBLE && action.requestFocus()) return ShelfCardFocus.FOCUSED
            return focusFirstCard().takeUnless { it == ShelfCardFocus.UNAVAILABLE }
                ?: if (focusHeaderAction()) ShelfCardFocus.FOCUSED else ShelfCardFocus.UNAVAILABLE
        }
        key as HomeFocusKey.ShelfCard
        val index = resolveListIndex(target.data.items.map { it.id }, key.cardId, key.index)
            ?: return if (focusHeaderAction()) ShelfCardFocus.FOCUSED else ShelfCardFocus.UNAVAILABLE
        return focusCard(index)
    }

    private fun hasCards() = selected?.data?.items?.isNotEmpty() == true

    private fun focusCardNow(index: Int): Boolean {
        val view = cards.layoutManager?.findViewByPosition(index) ?: if (index == 0) cards.getChildAt(0) else null
        return view?.requestFocus() == true
    }

    private fun retryPendingCardFocus() {
        val index = pendingCardIndex ?: return
        if (container.visibility == View.VISIBLE && focusCardNow(index)) pendingCardIndex = null
    }

    private fun focusFirstCard(): ShelfCardFocus = focusCard(0)

    private fun focusCard(index: Int): ShelfCardFocus {
        val focusedNow = focusCardNow(index)
        val result = resolveCardFocus(focusedNow, container.visibility == View.VISIBLE, hasCards())
        when (result) {
            ShelfCardFocus.FOCUSED -> pendingCardIndex = null
            ShelfCardFocus.PENDING -> {
                pendingCardIndex = index
                cards.scrollToPosition(index)
                cards.post { retryPendingCardFocus() }
            }
            ShelfCardFocus.UNAVAILABLE -> Unit
        }
        return result
    }

    private fun focusHeaderAction(): Boolean =
        (guide.visibility == View.VISIBLE && guide.requestFocus()) ||
            (next.visibility == View.VISIBLE && next.requestFocus())
}
