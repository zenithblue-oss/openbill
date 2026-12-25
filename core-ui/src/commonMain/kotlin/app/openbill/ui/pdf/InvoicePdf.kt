package app.openbill.ui.pdf

import app.openbill.ui.AppContainer
import app.openbill.ui.invoice.InvoiceDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What to do with a generated invoice PDF. */
enum class PdfAction(val label: String) {
    SHARE("Share"),
    PRINT("Print"),
    SAVE("Save as"),
    OPEN("Open in another app"),
    /** Every page as a PNG, for chat apps that preview images but not PDFs. */
    IMAGE("Share as image"),
}

/** Glue between settings, firm images and the layout engine; shared by share and preview. */
object InvoicePdf {
    suspend fun layout(
        container: AppContainer,
        firmId: String,
        doc: InvoiceDocument,
        style: InvoiceStyle = container.invoiceStyles.style(firmId).value,
    ): InvoiceLayout {
        val platform = container.platform
        val logo = if (style.options.showLogo) runCatching { platform.loadFirmImage(firmId, ImageKind.LOGO) }.getOrNull() else null
        val signature = if (style.options.showSignature) runCatching { platform.loadFirmImage(firmId, ImageKind.SIGNATURE) }.getOrNull() else null
        return withContext(Dispatchers.Default) {
            val qr = doc.paymentLink?.takeIf { style.options.showUpiQr }?.let { encodeQr(it) }
            InvoiceLayoutEngine.layout(LayoutInput(doc, style, platform.pdfFontMetrics, logo, signature, qr))
        }
    }

    suspend fun share(container: AppContainer, firmId: String, doc: InvoiceDocument, style: InvoiceStyle = container.invoiceStyles.style(firmId).value): String? =
        container.platform.invoicePdfAction(doc, layout(container, firmId, doc, style), PdfAction.SHARE)

    /** The receipt as graphics for a thermal printer, one cut per copy; a page template falls back to the 80 mm receipt. */
    suspend fun thermalImage(container: AppContainer, firmId: String, doc: InvoiceDocument, style: InvoiceStyle): ByteArray {
        val roll = if (style.template.paper.thermal) style else style.copy(template = InvoiceTemplate.RECEIPT_80_TAX)
        val paper = roll.template.paper
        val layout = layout(container, firmId, doc, roll)
        return withContext(Dispatchers.Default) {
            layout.pages.indices.map { i ->
                val page = checkNotNull(container.platform.renderPagePreview(layout, i, EscPos.pagePixels(paper)))
                val pixels = IntArray(page.width * page.height).also { page.readPixels(it) }
                EscPos.raster(pixels, page.width, page.height, paper)
            }.reduce(ByteArray::plus)
        }
    }
}

/** This document asking for [duePaise] by UPI; no link, so no QR either, when nothing is due or no UPI ID is set. */
fun InvoiceDocument.withUpiLink(upiId: String, duePaise: Long = grandTotalPaise): InvoiceDocument = copy(
    paymentLink = if (upiId.isBlank() || duePaise <= 0) null
    else InvoiceLayoutEngine.upiUri(upiId.trim(), seller.name, minOf(duePaise, grandTotalPaise), number),
)

/** Android refuses to draw a bitmap over 100 MB (26 million pixels); an A4 page at 4096 px wide has 23.7 million. */
private const val MAX_BITMAP_PIXELS = 24_000_000f

/** Pixels per point for [page] at [widthPx] wide; less for a long receipt, whose bitmap would be too large to draw. */
fun bitmapScale(page: PdfPage, widthPx: Int): Float =
    minOf(widthPx / page.width, kotlin.math.sqrt(MAX_BITMAP_PIXELS / (page.width * page.height)))

/** Decodes PNG/JPEG bytes for on-screen display (logo previews). */
expect fun decodeImageBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap?
