package app.openbill.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * True while the app lock covers screens that stay composed under it. Dialogs, sheets and menus are windows of their
 * own and would show above the lock screen, so none may be composed while this is true: [AlertDialog] below
 * checks it, and every direct Dialog, DatePickerDialog, ModalBottomSheet and DropdownMenu checks this itself.
 */
val LocalAppLocked = staticCompositionLocalOf { false }

/** The Material alert dialog, withheld while the app is locked. Use this one, never the Material one directly. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    if (LocalAppLocked.current) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest, confirmButton = confirmButton, dismissButton = dismissButton, icon = icon, title = title, text = text,
    )
}

/**
 * Keeps [content] and its unsaved input alive while [locked], but out of reach: not placed, so it is neither drawn
 * nor touchable, absent from the accessibility tree, and closed to focus and key events.
 */
@Composable
fun LockableShell(locked: Boolean, content: @Composable () -> Unit) {
    val focusManager = LocalFocusManager.current
    LaunchedEffect(locked) { if (locked) focusManager.clearFocus(force = true) }
    CompositionLocalProvider(LocalAppLocked provides locked) {
        Layout(
            content = content,
            modifier = if (!locked) {
                Modifier
            } else {
                Modifier
                    .clearAndSetSemantics {}
                    .onPreviewKeyEvent { true }
                    .focusProperties { onEnter = { cancelFocusChange() } }
                    .focusGroup()
            },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                if (!locked) placeables.forEach { it.place(0, 0) }
            }
        }
    }
}
