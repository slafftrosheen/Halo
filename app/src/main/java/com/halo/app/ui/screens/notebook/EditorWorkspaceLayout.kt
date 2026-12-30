package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Keep the workspace mounted while the user opens a picker, a command sheet or a review.
 * The order matters for Back. Reviews are composed last, above the editor that opened them.
 * Each slot owns its recomposition and bytecode. Inlining the full editor in a Column can
 * exceed the JVM method limit, especially with instrument actions and pointer gestures.
 */
@Composable
internal fun EditorWorkspaceLayout(
    modifier: Modifier,
    dockAtStart: Boolean,
    dock: (@Composable () -> Unit)?,
    deskModifier: Modifier = Modifier,
    gutter: Dp = 0.dp,
    available: Boolean = true,
    dialogs: @Composable () -> Unit,
    menus: @Composable () -> Unit,
    heading: @Composable ColumnScope.() -> Unit,
    instruments: @Composable ColumnScope.() -> Unit,
    notices: @Composable ColumnScope.() -> Unit,
    content: @Composable RowScope.() -> Unit,
    bottomBar: @Composable ColumnScope.() -> Unit,
    reviews: @Composable () -> Unit = {},
) {
    dialogs()
    menus()
    Column(modifier) {
        heading()
        if (available) {
            instruments()
            notices()
            // Moving the inspector to the other edge must preserve its search and scroll.
            val currentDock by rememberUpdatedState(dock)
            val inspector: @Composable () -> Unit = remember {
                movableContentOf { -> currentDock?.invoke() }
            }
            Row(Modifier.fillMaxWidth().weight(1f).then(deskModifier),
                horizontalArrangement = Arrangement.spacedBy(gutter)) {
                if (dockAtStart && dock != null) inspector()
                content()
                if (!dockAtStart && dock != null) inspector()
            }
            bottomBar()
        }
    }
    reviews()
}
