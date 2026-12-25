package app.openbill.ui.pdf

import app.openbill.ui.invoice.InvoiceDocument

/**
 * Raw ESC/POS for roll printers. [receipt] is the plain text form and the default: 32 columns on
 * 58 mm, 48 on 80 mm (Font A), ASCII only because code pages differ between printers: "₹" prints as
 * "Rs." and any other non-ASCII character as "?". [raster] prints the rendered receipt as a picture, with
 * all the PDF receipt has: Hindi, the UPI QR, logo, notes and terms. It is slower and needs GS v 0.
 */
object EscPos {
    /** Rows per GS v 0 command, so that a long receipt never needs more than 9 KB of printer memory at once. */
    private const val BAND_ROWS = 128

    /** Pixels lighter than this stay white. High, so that light logo colours and thin strokes still print. */
    private const val WHITE_FROM = 190

    /** Dots a printer puts across [paper]: 48 mm and 72 mm at 203 dpi (8 dots per mm). */
    fun dots(paper: Paper): Int = if (paper == Paper.THERMAL_58) 384 else 576

    /** Width at which to render a [ReceiptLayout] page so that the part between its margins is [dots] wide. */
    fun pagePixels(paper: Paper): Int =
        (dots(paper) * paper.width / (paper.width - 2 * ReceiptLayout.sideMargin(paper))).toInt()

    /** Whether [bytes] come from [raster]: its first command after the reset is GS v 0. */
    fun isPicture(bytes: ByteArray): Boolean = bytes.size > 3 && bytes[2].toInt() == 0x1D && bytes[3].toInt() == 0x76

    /** One receipt page of [argb] pixels, [width] by [height], as black-and-white graphics; the side margins are left out. */
    fun raster(argb: IntArray, width: Int, height: Int, paper: Paper): ByteArray {
        val dots = dots(paper)
        val skip = (width - dots) / 2
        fun dark(col: Int, row: Int): Boolean {
            val x = skip + col
            if (x !in 0 until width) return false
            val p = argb[row * width + x]
            return ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000 < WHITE_FROM
        }
        val rows = ((0 until height).lastOrNull { row -> (0 until dots).any { dark(it, row) } } ?: -1) + 1
        val out = ArrayList<Byte>(rows * dots / 8 + 64)
        fun raw(vararg b: Int) = b.forEach { out += it.toByte() }
        raw(0x1B, 0x40) // initialise
        for (top in 0 until rows step BAND_ROWS) {
            val n = minOf(BAND_ROWS, rows - top)
            raw(0x1D, 0x76, 0x30, 0x00, dots / 8, 0x00, n, 0x00)
            for (row in top until top + n) for (col in 0 until dots step 8) raw((0..7).fold(0) { b, i -> b shl 1 or (if (dark(col + i, row)) 1 else 0) })
        }
        raw(0x0A, 0x0A, 0x0A)
        raw(0x1D, 0x56, 0x42, 0x00) // feed and partial cut
        return out.toByteArray()
    }

    fun receipt(doc: InvoiceDocument, paper: Paper): ByteArray {
        val cols = if (paper == Paper.THERMAL_58) 32 else 48
        val out = ArrayList<Byte>(2048)
        fun raw(vararg b: Int) = b.forEach { out += it.toByte() }
        fun line(s: String = "") {
            ascii(s).forEach { out += it.code.toByte() }
            raw(0x0A)
        }
        fun wrap(s: String, width: Int = cols): List<String> =
            ascii(s).split(' ').filter { it.isNotEmpty() }.flatMap { it.chunked(width) }.fold(mutableListOf<String>()) { acc, w ->
                if (acc.isNotEmpty() && acc.last().length + 1 + w.length <= width) acc[acc.lastIndex] += " $w" else acc += w
                acc
            }
        fun row(label: String, value: String) {
            val l = ascii(label)
            val v = ascii(value)
            if (l.length + 1 + v.length <= cols) line(l + v.padStart(cols - l.length)) else { wrap(l).forEach(::line); line(v.padStart(cols)) }
        }
        fun align(n: Int) = raw(0x1B, 0x61, n)
        fun bold(on: Boolean) = raw(0x1B, 0x45, if (on) 1 else 0)
        fun rule() = line("-".repeat(cols))

        raw(0x1B, 0x40) // initialise
        align(1)
        bold(true)
        raw(0x1D, 0x21, 0x11) // double width and height
        wrap(doc.seller.name, cols / 2).forEach(::line)
        raw(0x1D, 0x21, 0x00)
        bold(false)
        doc.seller.addressLines.forEach { a -> wrap(a).forEach(::line) }
        doc.seller.gstin?.let { line("GSTIN: $it") }
        doc.seller.phone?.let { line("Ph: $it") }
        rule()
        bold(true)
        line(doc.title.uppercase())
        bold(false)
        doc.statusNote?.let { s -> wrap(s).forEach(::line) }
        align(0)
        row("No. ${doc.number}", doc.date)
        doc.dueDate?.let { row("Due", it) }
        doc.buyer?.let { b ->
            wrap("${if (doc.partyLabel == "SUPPLIER") "Supplier" else "To"}: ${b.name}").forEach(::line)
            b.gstin?.let { row("GSTIN", it) }
            b.phone?.let { row("Phone", it) }
        }
        rule()
        doc.lines.forEach { l ->
            wrap("${l.index}. ${l.description}").forEach(::line)
            row("   ${l.quantity} x ${l.rate}", l.amount)
        }
        if (doc.lines.isNotEmpty()) rule()
        doc.totals.forEach { (l, v) -> row(l, v) }
        bold(true)
        raw(0x1D, 0x21, 0x01) // double height keeps the column count
        row("TOTAL", doc.grandTotal)
        raw(0x1D, 0x21, 0x00)
        bold(false)
        wrap(doc.amountInWords).forEach(::line)
        if (doc.reverseCharge) line("Tax payable on reverse charge: Yes")
        doc.details.forEach { (k, v) -> wrap("$k: $v").forEach(::line) }
        rule()
        align(1)
        line("Thank you. Please visit again.")
        raw(0x0A, 0x0A, 0x0A)
        raw(0x1D, 0x56, 0x42, 0x00) // feed and partial cut
        return out.toByteArray()
    }

    internal fun ascii(s: String): String = buildString {
        s.forEach { c ->
            when {
                c == '₹' -> append("Rs.")
                c == '−' || c == '–' || c == '—' -> append('-')
                c.isWhitespace() -> append(' ')
                c.code in 0x20..0x7E -> append(c)
                else -> append('?')
            }
        }
    }
}
