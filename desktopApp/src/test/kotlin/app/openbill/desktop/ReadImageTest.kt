package app.openbill.desktop

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadImageTest {
    private fun read(suffix: String, bytes: ByteArray, maxEdge: Int): BufferedImage {
        val file = File.createTempFile("openbill-image", suffix)
        try {
            file.writeBytes(bytes)
            return ImageIO.read(DesktopPlatformServices.readImage(file, maxEdge).bytes.inputStream())
        } finally {
            file.delete()
        }
    }

    private fun encode(image: BufferedImage, format: String) = ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()

    @Test
    fun aPhotoTakenWithATurnedPhoneIsUpright() {
        val image = BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = Color.RED
            fillRect(0, 0, 40, 40)
            color = Color.BLUE
            fillRect(40, 0, 40, 40)
            dispose()
        }
        val jpeg = encode(image, "jpg")
        // EXIF orientation 6 ("turn a quarter clockwise"), placed right after the start marker.
        val exif = "FFE10022" + "457869660000" + "4D4D002A00000008" + "0001" + "011200030000000100060000" + "00000000"
        val turned = jpeg.copyOfRange(0, 2) + exif.chunked(2).map { it.toInt(16).toByte() } + jpeg.copyOfRange(2, jpeg.size)

        val out = read(".jpg", turned, 600)
        assertEquals(40 to 80, out.width to out.height)
        val top = Color(out.getRGB(20, 10))
        val bottom = Color(out.getRGB(20, 70))
        assertTrue(top.red > 150 && top.blue < 100, "$top")
        assertTrue(bottom.blue > 150 && bottom.red < 100, "$bottom")
    }

    @Test
    fun aLargePictureIsReadScaledDownAndStaysTransparent() {
        val image = BufferedImage(5000, 200, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color.BLACK
            fillRect(0, 0, 2500, 200)
            dispose()
        }
        val out = read(".png", encode(image, "png"), 600)
        assertTrue(out.width in 599..600, "${out.width}")
        assertEquals(255, out.getRGB(100, out.height / 2) ushr 24)
        assertEquals(0, out.getRGB(500, out.height / 2) ushr 24)
    }
}
