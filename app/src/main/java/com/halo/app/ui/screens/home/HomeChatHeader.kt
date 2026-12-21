package com.halo.app.ui.screens.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

@Composable
private fun ChatShortcuts(onLocalActions: () -> Unit, onSearch: (() -> Unit)?, canSearch: Boolean,
    showSearchLabel: Boolean = false) {
    val localLabel = stringResource(R.string.local_tools_group)
    val searchLabel = stringResource(R.string.home_search_saved)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(onClick = onLocalActions, shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = localLabel }) {
            HaloIcon(HaloGlyph.ACTION, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.chat_shortcut_actions), style = MaterialTheme.typography.labelLarge)
        }
        if (onSearch != null) {
            if (showSearchLabel) {
                TextButton(onClick = onSearch, enabled = canSearch,
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = searchLabel }) {
                    HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.chat_shortcut_search))
                }
            } else IconButton(onClick = onSearch, enabled = canSearch, modifier = Modifier.size(48.dp)) {
                HaloIcon(HaloGlyph.SEARCH, searchLabel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeChatActions(
    canStartNew: Boolean,
    canClear: Boolean,
    onNew: () -> Unit,
    onClear: () -> Unit,
    onHistory: () -> Unit,
    onVoiceMode: (() -> Unit)? = null,
    titleModifier: Modifier? = null,
    onFindSaved: (() -> Unit)? = null,
    onMakePrivate: (() -> Unit)? = null,
    onLocalActions: (() -> Unit)? = null,
    canFindSaved: Boolean = true,
    onChooseProvider: (() -> Unit)? = null,
    onPlot: (() -> Unit)? = null,
    onConnections: (() -> Unit)? = null,
) {
    if (titleModifier != null || onLocalActions != null) {
        var options by remember { mutableStateOf(false) }
        val measure = rememberTextMeasurer()
        val title = stringResource(R.string.home_chat_title)
        val shortcut = stringResource(R.string.chat_shortcut_actions)
        val search = stringResource(R.string.chat_shortcut_search)
        val density = LocalDensity.current
        val headingStyle = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp)
        val actionStyle = MaterialTheme.typography.labelLarge
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Use the actual localized text widths. Keep 48 dp targets and move secondary items to More.
            val titleWidth = if (titleModifier == null) 0.dp else with(density) {
                measure.measure(title, headingStyle).size.width.toDp() + 10.dp
            }
            val actionWidth = with(density) { measure.measure(shortcut, actionStyle).size.width.toDp() } + 42.dp
            val shortcutWidth = if (onLocalActions == null) 0.dp else actionWidth + if (onFindSaved == null) 0.dp else 48.dp
            val split = onLocalActions != null && maxWidth < titleWidth + shortcutWidth + 48.dp
            val free = maxWidth - titleWidth - if (split) 0.dp else shortcutWidth
            val showNew = free >= 96.dp
            val showHistory = free >= 144.dp
            val showVoice = free >= 192.dp
            val navigationWidth = when {
                showVoice && onVoiceMode != null -> 192.dp
                showHistory -> 144.dp
                showNew -> 96.dp
                else -> 48.dp
            }
            val searchWidth = with(density) { measure.measure(search, actionStyle).size.width.toDp() } + 60.dp
            val labelSearch = maxWidth >= actionWidth + searchWidth + (if (split) 0.dp else titleWidth + navigationWidth)
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (titleModifier != null) com.halo.app.ui.zone5.Zone5PageHeading(title,
                        modifier = Modifier.weight(1f).then(titleModifier))
                    if (!split && onLocalActions != null) ChatShortcuts(onLocalActions, onFindSaved, canFindSaved, labelSearch)
                    if (titleModifier == null) Spacer(Modifier.weight(1f))
                    if (showHistory) IconButton(onClick = onHistory, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_ic_history, uiText("Conversation history"), Modifier.size(24.dp))
                    }
                    if (showVoice && onVoiceMode != null) IconButton(onClick = onVoiceMode, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_ic_voice, uiText("Start Voice Mode"), Modifier.size(24.dp))
                    }
                    if (showNew) IconButton(onClick = onNew, enabled = canStartNew, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_ic_new_chat, stringResource(R.string.zone5_new_chat), Modifier.size(24.dp))
                    }
                    Box {
                        IconButton(onClick = { options = true }, modifier = Modifier.size(48.dp)) {
                            HaloIcon(R.drawable.halo_ic_more, stringResource(R.string.home_chat_options), Modifier.size(24.dp))
                        }
                        DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                            ChatExtras(onChooseProvider, onPlot, onConnections) { options = false }
                            if (!showNew) DropdownMenuItem(text = { Text(stringResource(R.string.zone5_new_chat)) },
                                leadingIcon = { HaloIcon(R.drawable.halo_ic_new_chat, null) },
                                enabled = canStartNew, onClick = { options = false; onNew() })
                            if (!showHistory) DropdownMenuItem(text = { Text(uiText("Conversation history")) },
                                leadingIcon = { HaloIcon(R.drawable.halo_ic_history, null) },
                                onClick = { options = false; onHistory() })
                            if (onLocalActions == null && onFindSaved != null) DropdownMenuItem(
                                enabled = canFindSaved,
                                text = { Text(stringResource(R.string.home_search_saved)) },
                                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(24.dp)) },
                                onClick = { options = false; onFindSaved() })
                            if (!showVoice && onVoiceMode != null) DropdownMenuItem(
                                text = { Text(uiText("Start Voice Mode")) },
                                leadingIcon = { HaloIcon(R.drawable.halo_ic_voice, null, Modifier.size(24.dp)) },
                                onClick = { options = false; onVoiceMode() })
                            if (onMakePrivate != null) DropdownMenuItem(
                                text = { Text(stringResource(R.string.halo11_private_lock_chat)) },
                                leadingIcon = { HaloIcon(HaloGlyph.SECURITY, null) },
                                enabled = canStartNew, onClick = { options = false; onMakePrivate() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.home_clear_chat)) },
                                leadingIcon = { HaloIcon(HaloGlyph.TRASH, null) },
                                enabled = canClear, onClick = { options = false; onClear() })
                        }
                    }
                }
                if (split && onLocalActions != null)
                    ChatShortcuts(onLocalActions, onFindSaved, canFindSaved, labelSearch)
            }
        }
        return
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        IconButton(onClick = onHistory, modifier = Modifier.size(48.dp)) {
            HaloIcon(R.drawable.halo_ic_history, uiText("Conversation history"), Modifier.size(24.dp))
        }
        if (onFindSaved != null) IconButton(onClick = onFindSaved, enabled = canFindSaved, modifier = Modifier.size(48.dp)) {
            HaloIcon(HaloGlyph.SEARCH, stringResource(R.string.home_search_saved), Modifier.size(24.dp))
        }
        TextButton(onClick = onNew, enabled = canStartNew, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.zone5_new_chat))
        }
        TextButton(onClick = onClear, enabled = canClear, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.home_clear_chat))
        }
        if (onVoiceMode != null) TextButton(onClick = onVoiceMode, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(uiText("Start Voice Mode"))
        }
    }
}

/** Conversation navigation stays above the thread; processing privacy stays in its existing shell owner. */
@Composable
private fun ChatExtras(choose: (() -> Unit)?, plot: (() -> Unit)?, connections: (() -> Unit)?, close: () -> Unit) {
    if (choose != null) DropdownMenuItem(text = { Text(stringResource(R.string.chat_choose_provider)) },
        leadingIcon = { HaloIcon(HaloGlyph.MODEL, null) }, onClick = { close(); choose() })
    if (connections != null) DropdownMenuItem(text = { Text(uiText("Apps & services")) },
        leadingIcon = { HaloIcon(HaloGlyph.TOOL, null) }, onClick = { close(); connections() })
    if (plot != null) DropdownMenuItem(text = { Text(stringResource(R.string.plot_title)) },
        leadingIcon = { Icon(painterResource(R.drawable.halo_chat_plot), null) }, onClick = { close(); plot() })
}

@Composable
internal fun HomeChatHeader(mode: String, modeEnabled: Boolean, onMode: () -> Unit,
    onHistory: () -> Unit, onNew: () -> Unit, onUpdates: () -> Unit,
    onActivity: () -> Unit, onClear: () -> Unit, onToday: (() -> Unit)? = null,
    modeMenu: (@Composable () -> Unit)? = null,
    surfaceSwitcher: (@Composable () -> Unit)? = null, onMakePrivate: (() -> Unit)? = null,
    chatActionsEnabled: Boolean = true, clearEnabled: Boolean = true, onLocalActions: (() -> Unit)? = null,
    onFindSaved: (() -> Unit)? = null, canFindSaved: Boolean = true,
    onChooseProvider: (() -> Unit)? = null, onPlot: (() -> Unit)? = null, onConnections: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    val shortScreen = LocalConfiguration.current.screenHeightDp < 480
    @Composable fun ModeControl() {
        Box {
            TextButton(onClick = onMode, enabled = modeEnabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(mode, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                HaloIcon(HaloGlyph.NEXT, null, Modifier.size(14.dp))
            }
            modeMenu?.invoke()
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onHistory, modifier = Modifier.size(48.dp)) {
                HaloIcon(R.drawable.halo_ic_history, uiText("Conversation history"), Modifier.size(24.dp))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (shortScreen) ModeControl()
                else if (surfaceSwitcher != null) surfaceSwitcher()
                else Image(painterResource(if (MaterialTheme.colorScheme.background.luminance() < .5f)
                    R.drawable.halo_wordmark_dark else R.drawable.halo_wordmark_light),
                    uiText("halo"), Modifier.width(64.dp).height(28.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurface))
            }
            IconButton(onClick = onNew, enabled = chatActionsEnabled, modifier = Modifier.size(48.dp)) {
                HaloIcon(R.drawable.halo_ic_new_chat, uiText("New conversation"), Modifier.size(24.dp))
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_more, stringResource(R.string.home_chat_options), Modifier.size(24.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ChatExtras(onChooseProvider, onPlot, onConnections) { menu = false }
                    if (shortScreen && surfaceSwitcher != null) Box(Modifier.padding(8.dp)) { surfaceSwitcher() }
                    DropdownMenuItem(text = { Text(uiText("Updates")) }, onClick = { menu = false; onUpdates() })
                    onToday?.let { action ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.home_your_day)) }, onClick = { menu = false; action() })
                    }
                    DropdownMenuItem(text = { Text(uiText("Open Activity")) }, onClick = { menu = false; onActivity() })
                    onMakePrivate?.let { protect ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.halo11_private_lock_chat)) },
                            onClick = { menu = false; protect() })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.home_clear_chat)) },
                        enabled = clearEnabled, onClick = { menu = false; onClear() })
                }
            }
        }
        if (onLocalActions == null) {
            if (!shortScreen) Box(Modifier.align(Alignment.CenterHorizontally)) { ModeControl() }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChatShortcuts(onLocalActions, onFindSaved, canFindSaved)
            if (!shortScreen) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ModeControl() }
        }
    }
}
