package com.halo.app.ui.instruments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.launch

/** Keep complete buttons visible next to Search and Tools. Pages can be swiped or stepped. */
internal fun quickSlots(width: Int, fontScale: Float, labels: Boolean, count: Int): Int {
    if (count < 2) return 1
    val unit = if (labels) (84 * fontScale.coerceAtLeast(1f)).toInt() else 52
    if (count * unit <= width) return count
    return ((width - 48) / unit).coerceIn(1, count)
}

@Composable
internal fun QuickInstrumentStrip(
    ids: List<String>, focusId: String?, labels: Boolean, animate: Boolean,
    modifier: Modifier = Modifier, control: @Composable (String, Boolean) -> Unit,
) {
    if (ids.isEmpty()) { Spacer(modifier); return }
    BoxWithConstraints(modifier) {
        val width = maxWidth.value.toInt()
        val scale = LocalDensity.current.fontScale
        val slots = quickSlots(width, scale, labels, ids.size)
        val pages = (ids.size + slots - 1) / slots
        val focusPage = ids.indexOfFirst { it == focusId }.takeIf { it >= 0 }?.div(slots)
        val pager = rememberPagerState(initialPage = focusPage ?: 0) { pages }
        val scope = rememberCoroutineScope()
        LaunchedEffect(focusId, focusPage, slots) {
            if (focusPage != null) pager.scrollToPage(focusPage)
        }
        val withNext = pages > 1 && width >= 96
        val stacked = labels && (width - if (withNext) 48 else 0) / slots < 140 * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    repeat(slots) { index ->
                        val id = ids.getOrNull(page * slots + index)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (id != null) key(id) { control(id, stacked) }
                        }
                    }
                }
            }
            if (withNext) {
                val current = pager.currentPage.coerceIn(0, pages - 1)
                IconButton(onClick = {
                    scope.launch {
                        val next = (current + 1) % pages
                        if (animate && next != 0) pager.animateScrollToPage(next) else pager.scrollToPage(next)
                    }
                }, modifier = Modifier.size(48.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HaloIcon(R.drawable.halo_control_chevron_right,
                            stringResource(R.string.instrument_next_page, current + 1, pages), Modifier.size(20.dp))
                        Text("${current + 1}/$pages", style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
                    }
                }
            }
        }
    }
}

/** Hints never grab focus or open the settings sheet when a pointer rests over a tool. */
@Composable
internal fun InstrumentTip(title: String, detail: String?) {
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val location = remember(gap) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset {
                val x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                val top = anchorBounds.top - gap - popupContentSize.height
                val y = if (top >= 0) top else anchorBounds.bottom + gap
                return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
            }
        }
    }
    Popup(popupPositionProvider = location, properties = PopupProperties(
        focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        androidx.compose.material3.Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.widthIn(max = 260.dp)) {
            Text(listOfNotNull(title, detail).joinToString("  ·  "), Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}
