package com.halo.app.ui.screens.home

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt

/** Coordinates are relative to the inner transcript column, independent of scrolling. */
internal class HomeReplyAnchor {
    private var top by mutableStateOf<Int?>(null)
    var preferEnd by mutableStateOf(false)

    fun measure(): Modifier = Modifier.onPlaced { layout ->
        top = layout.positionInParent().y.roundToInt().coerceAtLeast(0)
    }

    fun target(bottom: Int): Int? {
        if (preferEnd) return bottom
        // Include trailing cards and padding in the fit check. Never hide the start of this answer.
        return top?.coerceAtMost(bottom)
    }
}

/** Presentation-only scroll memory. Neither history inspection nor restoration changes a run. */
@Composable
internal fun rememberHomeFeedFollowing(scroll: ScrollState, conversationKey: String?, recoveryRequest: String? = null,
    anchor: HomeReplyAnchor? = null): MutableState<Boolean> {
    val positions = rememberSaveable { hashMapOf<String, Int>() }
    val modes = rememberSaveable { hashMapOf<String, Boolean>() }
    val key = conversationKey.orEmpty()
    val following = remember(key) { mutableStateOf(modes[key] ?: true) }
    val latestAnchor by rememberUpdatedState(anchor)
    // Recovery is rendered at the live tail. It must never seize a reader's position.
    LaunchedEffect(key, scroll) {
        if (!following.value) positions[key]?.let { scroll.scrollTo(it) }
        var previousPosition = scroll.value
        snapshotFlow {
            val reply = latestAnchor
            val target = if (reply == null) scroll.maxValue else reply.target(scroll.maxValue)
            FeedScrollObservation(scroll.value, scroll.maxValue, scroll.isScrollInProgress, following.value, target)
        }.collect { (position, bottom, scrolling, live, target) ->
                if (scrolling && position != previousPosition) {
                    if (position == bottom) {
                        latestAnchor?.preferEnd = true
                        following.value = true
                    } else if (position < previousPosition || target != bottom) {
                        following.value = false
                    }
                }
                previousPosition = position
                positions[key] = position
                modes[key] = following.value
                if (!scrolling && live && following.value && bottom != Int.MAX_VALUE && target != null && target != position) {
                    scroll.scrollTo(target)
                    previousPosition = scroll.value
                }
            }
    }
    DisposableEffect(key, scroll) {
        onDispose { positions[key] = scroll.value; modes[key] = following.value }
    }
    return following
}

private data class FeedScrollObservation(val position: Int, val bottom: Int, val scrolling: Boolean, val live: Boolean, val target: Int?)
