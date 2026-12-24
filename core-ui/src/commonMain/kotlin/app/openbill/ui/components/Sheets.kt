package app.openbill.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.ui.format.Fmt
import app.openbill.ui.nav.LocalKeyRootFocus
import app.openbill.ui.format.PickerDates
import app.openbill.ui.theme.LocalReducedMotion
import app.openbill.ui.theme.Motion
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.motionTween
import app.openbill.ui.theme.platformPrefersKeyboard
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.sheet_nothing_to_choose_yet
import app.openbill.ui.res.sheet_search
import app.openbill.ui.res.sheet_clear_search
import app.openbill.ui.res.sheet_nothing_matches
import app.openbill.ui.res.sheet_selected
import app.openbill.ui.res.sheet_choose_a_date
import app.openbill.ui.res.sheet_clear_label
import app.openbill.ui.res.sheet_ok
import app.openbill.ui.res.sheet_cancel
import app.openbill.ui.res.sheet_close

/**
 * Searchable single-choice picker in a modal bottom sheet. [header] sits above the options
 * (e.g. a "New party" quick action); [emptyText] shows when there are no options at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> PickerSheet(
    title: String,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    supporting: (T) -> String? = { null },
    selected: (T) -> Boolean = { false },
    key: ((T) -> Any)? = null,
    searchable: Boolean = options.size > 8,
    emptyText: String = stringResource(Res.string.sheet_nothing_to_choose_yet),
    header: (@Composable () -> Unit)? = null,
    /** Optional per-row leading content, such as an item photo. */
    leading: (@Composable (T) -> Unit)? = null,
) {
    if (LocalAppLocked.current) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = searchable)
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val filtered = if (q.isEmpty()) options else options.filter {
        label(it).contains(q, ignoreCase = true) || (supporting(it)?.contains(q, ignoreCase = true) ?: false)
    }
    val searchFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    if (searchable && platformPrefersKeyboard) {
        LaunchedEffect(Unit) { runCatching { searchFocus.requestFocus() } }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.sm).semantics { heading() },
            )
            if (searchable) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(Res.string.sheet_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.sheet_clear_search)) } }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    // Enter picks the first match; Down arrow moves into the list (desktop keyboard use).
                    keyboardActions = KeyboardActions(onSearch = { filtered.firstOrNull()?.let(onSelect) }),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.xs)
                        .focusRequester(searchFocus)
                        .onPreviewKeyEvent { e ->
                            if (e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown) {
                                focusManager.moveFocus(FocusDirection.Down)
                            } else {
                                false
                            }
                        },
                )
            }
            header?.invoke()
            if (header != null) HorizontalDivider()
            if (filtered.isEmpty()) {
                Text(
                    if (options.isEmpty()) emptyText else stringResource(Res.string.sheet_nothing_matches, q),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.lg),
                )
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(filtered, key = key) { option ->
                    val isSelected = selected(option)
                    ListItem(
                        leadingContent = leading?.let { l -> { l(option) } },
                        headlineContent = { Text(label(option), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = supporting(option)?.let { s -> { Text(s, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                        trailingContent = if (isSelected) {
                            { Icon(Icons.Filled.Check, contentDescription = stringResource(Res.string.sheet_selected), tint = MaterialTheme.colorScheme.primary) }
                        } else {
                            null
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clickable { onSelect(option) },
                    )
                }
            }
        }
    }
}

/** Date field that opens the Material date picker; the value is a [LocalDate]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    label: String,
    date: LocalDate?,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    /** Non-null for an optional date: shows a clear button once a date is set. */
    onClear: (() -> Unit)? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    @Composable
    fun field(m: Modifier) = PickerField(
        label = label,
        value = date?.let { Fmt.dateLong(it) } ?: "",
        onClick = { open = true },
        modifier = m,
        error = error,
        placeholder = stringResource(Res.string.sheet_choose_a_date),
        trailingIcon = Icons.Filled.DateRange,
    )
    if (onClear != null && date != null) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            field(Modifier.weight(1f))
            IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.sheet_clear_label, label)) }
        }
    } else {
        field(modifier)
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date?.let { PickerDates.toUtcMillis(it) })
        if (!LocalAppLocked.current) DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { onDateChange(PickerDates.fromUtcMillis(it)) }
                        open = false
                    },
                    enabled = state.selectedDateMillis != null,
                ) { Text(stringResource(Res.string.sheet_ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.sheet_cancel)) } },
        ) {
            // The calendar needs ~570dp; on short windows (phone landscape, large font) the dialog
            // squeezed it so the grid overlapped its own buttons. Scrolling keeps it at full size.
            DatePicker(state = state, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

/**
 * Full-screen dialog drawn inside the window (M3 "full-screen dialog" pattern). The confirm
 * action lives in the top bar so the keyboard can never hide it, and the body pads for the IME.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenEditor(
    visible: Boolean,
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val keyRoot = LocalKeyRootFocus.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            shown = true
        } else if (shown) {
            shown = false
            keyRoot?.let { runCatching { it.requestFocus() } }
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) EnterTransition.None else slideInVertically(motionTween(false, Motion.MEDIUM2, Motion.EmphasizedDecelerate)) { it / 4 } + fadeIn(motionTween(false, Motion.SHORT4)),
        exit = if (reduced) ExitTransition.None else slideOutVertically(motionTween(false, Motion.SHORT4, Motion.EmphasizedAccelerate)) { it / 4 } + fadeOut(motionTween(false, Motion.SHORT3)),
    ) {
        // Swallow taps so nothing underneath reacts while the editor is open (the tap catcher is
        // not a Tab stop). With a keyboard, focus moves to the editor's first field and Tab stays
        // inside: otherwise it stayed on the control that opened the editor (e.g. the Bill-to
        // card), so typing a space re-triggered that control underneath.
        val bodyFocus = remember { FocusRequester() }
        if (platformPrefersKeyboard) {
            LaunchedEffect(Unit) { runCatching { bodyFocus.requestFocus() } }
        }
        Surface(
            Modifier
                .fillMaxSize()
                .focusProperties { canFocus = false }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .focusProperties { if (visible) onExit = { cancelFocusChange() } }
                .focusGroup(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.sheet_close)) } },
                        actions = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
                    )
                },
            ) { padding ->
                CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = pageGutter, vertical = Spacing.sm)
                            .focusRequester(bodyFocus)
                            .focusGroup(),
                    ) {
                        content()
                    }
                }
            }
        }
    }
}
