package app.openbill.ui.setup

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.unit.IntRect
import app.openbill.ui.pdf.LogoImage
import java.io.ByteArrayOutputStream

internal actual fun cropImage(image: LogoImage, rect: IntRect, maxEdgePx: Int): LogoImage {
    val source = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size) ?: error("not a supported image")
    val part = Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
    val scale = minOf(1f, maxEdgePx.toFloat() / maxOf(part.width, part.height))
    val out = if (scale < 1f) {
        Bitmap.createScaledBitmap(part, maxOf(1, (part.width * scale).toInt()), maxOf(1, (part.height * scale).toInt()), true)
    } else {
        part
    }
    val bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return LogoImage(bytes, out.width, out.height)
}
