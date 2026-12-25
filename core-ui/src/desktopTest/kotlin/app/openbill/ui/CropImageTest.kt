package app.openbill.ui

import app.openbill.ui.pdf.LogoImage
import app.openbill.ui.setup.CropFrame
import app.openbill.ui.setup.cropImage
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

class CropImageTest {
    @Test
    fun theFrameIsCutOutScaledDownAndStaysTransparent() {
        // Upright photo size (taller than wide); ink only in the right half.
        val image = BufferedImage(800, 1200, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color.BLUE
            fillRect(400, 0, 400, 1200)
            dispose()
        }
        val source = LogoImage(ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray(), 800, 1200)
        val cropped = cropImage(source, CropFrame(0.25f, 0f, 0.75f, 1f).pixels(800, 1200), 600)
        assertEquals(200 to 600, cropped.widthPx to cropped.heightPx)
        val out = ImageIO.read(cropped.bytes.inputStream())
        assertEquals(0, out.getRGB(50, 300) ushr 24)
        assertEquals(Color.BLUE.rgb, out.getRGB(150, 300))
    }
}
