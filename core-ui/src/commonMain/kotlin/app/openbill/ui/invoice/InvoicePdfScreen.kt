package app.openbill.ui.invoice

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.errorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppLocked
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.labelRes
import app.openbill.ui.titleRes
import app.openbill.ui.descriptionRes
import app.openbill.ui.inventory.SwitchRow
import app.openbill.ui.pdf.CopyMode
import app.openbill.ui.pdf.InvoiceLayout
import app.openbill.ui.pdf.InvoicePdf
import app.openbill.ui.pdf.InvoiceTemplate
import app.openbill.ui.pdf.PdfAction
import app.openbill.ui.pdf.EscPos
import app.openbill.ui.pdf.Paper
import app.openbill.ui.settings.KEY_THERMAL_PICTURE
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString
import app.openbill.ui.res.Res
import app.openbill.ui.res.ipdf_could_not_action_pdf
import app.openbill.ui.res.ipdf_print_receipt_mm
import app.openbill.ui.res.ipdf_could_not_print
import app.openbill.ui.res.ipdf_cancel
import app.openbill.ui.res.ipdf_draft
import app.openbill.ui.res.ipdf_title
import app.openbill.ui.res.ipdf_share_pdf
import app.openbill.ui.res.ipdf_more_actions
import app.openbill.ui.res.ipdf_receipt_as_picture
import app.openbill.ui.res.ipdf_receipt_as_picture_supporting
import app.openbill.ui.res.ipdf_thermal_printer
import app.openbill.ui.res.ipdf_no_printer_found
import app.openbill.ui.res.ipdf_no_printer_access
import app.openbill.ui.res.ipdf_saved_as_default
import app.openbill.ui.res.ipdf_set_as_default
import app.openbill.ui.res.ipdf_could_not_render_pdf
import app.openbill.ui.res.ipdf_page_number
import app.openbill.ui.res.ipdf_page_of
import app.openbill.ui.res.ipdf_template_for_this_pdf
import app.openbill.ui.res.ipdf_copy_label

/**
 * In-app PDF viewer. Pages are rendered from the same laid-out draw commands that the PDF is
 * painted from, and every action (share, print, save, open) uses that same layout, so what is
 * shown is exactly what is sent. Template and copy label can be changed for this document
 * only, or saved as the default.
 */
@Composable
fun InvoicePdfScreen(
    container: AppContainer,
    session: Session,
    voucherId: String,
    onBack: () -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
    receipt: Boolean = false,
) {
    val firmId = session.firm.id
    val voucher by remember(voucherId) { container.repositories.vouchers.observeVoucher(voucherId) }.collectAsState(initial = null)
    val defaultStyle by remember(firmId) { container.invoiceStyles.style(firmId) }.collectAsState()
    val imageVersion by container.invoiceStyles.imageVersion.collectAsState()
    // A POS receipt keeps the firm's own roll template, or starts on the 80 mm receipt.
    var template by remember { mutableStateOf(if (receipt && !defaultStyle.template.paper.thermal) InvoiceTemplate.RECEIPT_80_TAX else null) }
    var copies by remember { mutableStateOf<CopyMode?>(null) }
    val style = defaultStyle.copy(
        template = template ?: defaultStyle.template,
        options = defaultStyle.options.copy(copies = copies ?: defaultStyle.options.copies),
    )
    var doc by remember { mutableStateOf<InvoiceDocument?>(null) }
    var layout by remember { mutableStateOf<InvoiceLayout?>(null) }
    val pages = remember { mutableStateListOf<ImageBitmap>() }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pickTemplate by remember { mutableStateOf(false) }
    var pickCopies by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var printers by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    backHandler(pickTemplate || pickCopies) { pickTemplate = false; pickCopies = false }

    LaunchedEffect(voucher) {
        voucher?.let { v -> doc = runCatching { buildInvoiceDocument(container, session, v) }.onFailure { error = it.message }.getOrNull() }
    }

    fun run(action: PdfAction) {
        val d = doc ?: return
        val l = layout ?: return
        busy = true
        scope.launch {
            runCatching { container.platform.invoicePdfAction(d, l, action) }.recorded(container, action.errorCode)
                .onSuccess { msg -> msg?.let { messages?.show(it) } }
                .onFailure { messages?.show(getString(Res.string.ipdf_could_not_action_pdf, getString(action.labelRes()).lowercase(), it.message.orEmpty())) }
            busy = false
        }
    }

    if (printers.isNotEmpty()) {
        val store = container.platform.settingsStore
        var picture by remember { mutableStateOf(store.getString(KEY_THERMAL_PICTURE) == "true") }
        AlertDialog(
            onDismissRequest = { printers = emptyList() },
            title = { Text(stringResource(Res.string.ipdf_print_receipt_mm, if (style.template.paper == Paper.THERMAL_58) "58" else "80")) },
            text = {
                Column {
                    SwitchRow(stringResource(Res.string.ipdf_receipt_as_picture), stringResource(Res.string.ipdf_receipt_as_picture_supporting), picture, {
                        picture = it
                        store.putString(KEY_THERMAL_PICTURE, it.toString())
                    })
                    printers.forEach { p ->
                        TextButton(onClick = {
                            printers = emptyList()
                            val d = doc ?: return@TextButton
                            busy = true
                            scope.launch {
                                runCatching {
                                    container.platform.thermalPrint(p, if (picture) InvoicePdf.thermalImage(container, firmId, d, style) else EscPos.receipt(d, style.template.paper))
                                }.recorded(container, ErrorCode.PRINT_RECEIPT)
                                    .onSuccess { msg -> msg?.let { messages?.show(it) } }
                                    .onFailure { messages?.show(getString(Res.string.ipdf_could_not_print, it.message.orEmpty())) }
                                busy = false
                            }
                        }) { Text(p) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { printers = emptyList() }) { Text(stringResource(Res.string.ipdf_cancel)) } },
        )
    }

    val draft = stringResource(Res.string.ipdf_draft)
    Scaffold(
        topBar = {
            AppTopBar(stringResource(Res.string.ipdf_title, voucher?.number ?: draft), onBack = onBack) {
                IconButton(onClick = { run(PdfAction.SHARE) }, enabled = layout != null && !busy) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.ipdf_share_pdf))
                }
                Box {
                    IconButton(onClick = { menu = true }, enabled = layout != null) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(Res.string.ipdf_more_actions)) }
                    DropdownMenu(expanded = menu && !LocalAppLocked.current, onDismissRequest = { menu = false }) {
                        listOf(PdfAction.IMAGE, PdfAction.PRINT, PdfAction.SAVE, PdfAction.OPEN).forEach { a ->
                            DropdownMenuItem(text = { Text(stringResource(a.labelRes())) }, onClick = { menu = false; run(a) }, enabled = !busy)
                        }
                        if (container.platform.supportsThermalPrint) {
                            DropdownMenuItem(text = { Text(stringResource(Res.string.ipdf_thermal_printer)) }, enabled = !busy, onClick = {
                                menu = false
                                scope.launch {
                                    runCatching { container.platform.thermalPrinters() }
                                        .onSuccess { if (it.isEmpty()) messages?.show(getString(Res.string.ipdf_no_printer_found)) else printers = it }
                                        .onFailure { messages?.show(it.message ?: getString(Res.string.ipdf_no_printer_access)) }
                                }
                            })
                        }
                    }
                }
            }
        },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val savedAsDefault = stringResource(Res.string.ipdf_saved_as_default)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.md, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = { pickTemplate = true },
                    label = { Text("${stringResource(style.template.titleRes())} · ${style.template.paper.label}") },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
                AssistChip(
                    onClick = { pickCopies = true },
                    label = { Text(stringResource(style.options.copies.labelRes())) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
                if (style != defaultStyle) {
                    TextButton(onClick = {
                        container.invoiceStyles.update(firmId) { style }
                        template = null
                        copies = null
                        messages?.show(savedAsDefault)
                    }) { Text(stringResource(Res.string.ipdf_set_as_default)) }
                }
            }
            HorizontalDivider()
            BoxWithConstraints(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val density = LocalDensity.current
                val viewport = maxWidth
                // Re-render at (page width x zoom) once zoom settles; the old bitmaps stay until the new ones are ready.
                var settledZoom by remember { mutableFloatStateOf(1f) }
                LaunchedEffect(zoom) { delay(150); settledZoom = zoom }
                val renderPx = with(density) {
                    val px = ((viewport - Spacing.md * 2).toPx() * settledZoom).toInt()
                    (((px + 255) / 256) * 256).coerceIn(512, 4096)
                }
                LaunchedEffect(doc, style, imageVersion) {
                    val d = doc ?: return@LaunchedEffect
                    error = null
                    runCatching { layout = InvoicePdf.layout(container, firmId, d, style) }
                        .onFailure { error = getString(Res.string.ipdf_could_not_render_pdf, it.message.orEmpty()) }
                }
                LaunchedEffect(layout, renderPx) {
                    val l = layout ?: return@LaunchedEffect
                    runCatching {
                        val images = l.pages.indices.mapNotNull { container.platform.renderPagePreview(l, it, renderPx) }
                        pages.clear()
                        pages.addAll(images)
                    }.onFailure { error = getString(Res.string.ipdf_could_not_render_pdf, it.message.orEmpty()) }
                }
                val listState = rememberLazyListState()
                val current by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }
                when {
                    error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(Spacing.lg))
                    pages.isEmpty() -> LoadingState()
                    else -> {
                        val pageWidth = (viewport - Spacing.md * 2) * zoom
                        Box(
                            Modifier.fillMaxSize()
                                .horizontalScroll(rememberScrollState())
                                .pointerInput(Unit) {
                                    // Two-finger pinch zooms; one finger keeps scrolling.
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        do {
                                            val event = awaitPointerEvent()
                                            if (event.changes.count { it.pressed } >= 2) {
                                                val z = event.calculateZoom()
                                                if (z != 1f) {
                                                    zoom = (zoom * z).coerceIn(1f, 4f)
                                                    event.changes.forEach { it.consume() }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                },
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.width(pageWidth + Spacing.md * 2).fillMaxSize(),
                                contentPadding = PaddingValues(Spacing.md),
                                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                itemsIndexed(pages) { i, page ->
                                    Image(
                                        page,
                                        contentDescription = stringResource(Res.string.ipdf_page_number, i + 1),
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier.width(pageWidth)
                                            .aspectRatio(page.width.toFloat() / page.height)
                                            .shadow(2.dp, RoundedCornerShape(2.dp))
                                            .background(Color.White),
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(Spacing.lg),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = Spacing.xs)) {
                                TextButton(onClick = { zoom = (zoom / 1.25f).coerceAtLeast(1f) }, enabled = zoom > 1f) {
                                    Text("−", color = MaterialTheme.colorScheme.inverseOnSurface)
                                }
                                Text(stringResource(Res.string.ipdf_page_of, current, pages.size), style = MaterialTheme.typography.labelLarge)
                                TextButton(onClick = { zoom = (zoom * 1.25f).coerceAtMost(4f) }) {
                                    Text("+", color = MaterialTheme.colorScheme.inverseOnSurface)
                                }
                            }
                        }
                        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp))
                    }
                }
            }
        }
    }

    if (pickTemplate) {
        val templateTitles = InvoiceTemplate.entries.associateWith { stringResource(it.titleRes()) }
        val templateDescriptions = InvoiceTemplate.entries.associateWith { stringResource(it.descriptionRes()) }
        PickerSheet(
            title = stringResource(Res.string.ipdf_template_for_this_pdf),
            options = InvoiceTemplate.entries.toList(),
            label = { templateTitles[it] ?: it.title },
            supporting = { "${it.paper.label} · ${templateDescriptions[it] ?: it.description}" },
            selected = { it == style.template },
            onSelect = { t -> template = t; pickTemplate = false },
            onDismiss = { pickTemplate = false },
            searchable = false,
        )
    }
    if (pickCopies) {
        val copyLabels = CopyMode.entries.associateWith { stringResource(it.labelRes()) }
        PickerSheet(
            title = stringResource(Res.string.ipdf_copy_label),
            options = CopyMode.entries.toList(),
            label = { copyLabels[it] ?: it.label },
            selected = { it == style.options.copies },
            onSelect = { c -> copies = c; pickCopies = false },
            onDismiss = { pickCopies = false },
            searchable = false,
        )
    }
}
