package app.openbill.ui.pdf

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The bytes a thermal printer gets for a receipt sent as a picture, painted by the real PDF painter. */
class ThermalImageTest {
    private val link = InvoiceLayoutEngine.upiUri("shop@examplebank", "Sharma Stores", 94_500, "INV-1")
    private val templates = listOf(InvoiceTemplate.RECEIPT_58_TAX, InvoiceTemplate.RECEIPT_80_TAX)

    private fun print(template: InvoiceTemplate, item: String = "Rice", options: PrintOptions = PrintOptions()): ByteArray {
        val sample = EscPosTest().doc
        val doc = sample.copy(lines = sample.lines.map { it.copy(description = item) })
        val layout = InvoiceLayoutEngine.layout(LayoutInput(doc, InvoiceStyle(template, options = options), PdfFonts.metrics, qr = encodeQr(link)))
        val page = PdfBoxPainter.preview(layout, 0, EscPos.pagePixels(template.paper))
        return EscPos.raster(page.getRGB(0, 0, page.width, page.height, null, 0, page.width), page.width, page.height, template.paper)
    }

    /** Back from GS v 0 bands to pixels: width, height, ARGB. */
    private fun pixels(bytes: ByteArray): Triple<Int, Int, IntArray> {
        fun at(i: Int) = bytes[i].toInt() and 0xFF
        val out = ArrayList<Int>()
        var i = 2
        var stride = 0
        while (at(i) == 0x1D && at(i + 1) == 0x76) {
            stride = at(i + 4)
            val size = stride * at(i + 6)
            for (b in i + 8 until i + 8 + size) for (bit in 7 downTo 0) out += if (at(b) shr bit and 1 == 1) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            i += 8 + size
        }
        return Triple(stride * 8, out.size / (stride * 8), out.toIntArray())
    }

    @Test
    fun theUpiQrCanBeReadFromThePrintedDots() {
        templates.forEach { t ->
            val (w, h, argb) = pixels(print(t, options = PrintOptions(upiId = "shop@examplebank")))
            assertEquals(EscPos.dots(t.paper), w)
            val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, argb))), mapOf(DecodeHintType.TRY_HARDER to true))
            assertEquals(link, read.text, t.id)
        }
    }

    @Test
    fun hindiNamesAndTermsArePrinted() {
        templates.forEach { t ->
            // As text both names would be the same row of question marks.
            assertFalse(print(t, "\u091A\u093E\u0935\u0932").contentEquals(print(t, "\u0917\u0947\u0939\u0942")), t.id)
            assertTrue(print(t, options = PrintOptions(terms = "No return after 7 days")).size > print(t).size, t.id)
        }
    }
}
