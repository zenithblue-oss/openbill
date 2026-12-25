package app.openbill.ui.setup

import androidx.compose.ui.unit.IntRect
import app.openbill.ui.pdf.LogoImage
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

internal actual fun cropImage(image: LogoImage, rect: IntRect, maxEdgePx: Int): LogoImage {
    val source = ImageIO.read(image.bytes.inputStream()) ?: error("not a supported image")
    val scale = minOf(1.0, maxEdgePx.toDouble() / maxOf(rect.width, rect.height))
    val w = maxOf(1, (rect.width * scale).toInt())
    val h = maxOf(1, (rect.height * scale).toInt())
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    g.drawImage(source, 0, 0, w, h, rect.left, rect.top, rect.right, rect.bottom, null)
    g.dispose()
    val bytes = ByteArrayOutputStream().also { ImageIO.write(out, "png", it) }.toByteArray()
    return LogoImage(bytes, w, h)
}
