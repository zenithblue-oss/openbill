package app.openbill.ui.setup

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.openbill.ui.AppContainer
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.pdf.LogoImage
import app.openbill.ui.pdf.decodeImageBitmap
import app.openbill.ui.res.Res
import app.openbill.ui.res.img_crop
import app.openbill.ui.res.img_crop_cancel
import app.openbill.ui.res.img_crop_hint
import app.openbill.ui.res.img_crop_title
import app.openbill.ui.res.img_crop_whole
import app.openbill.ui.theme.Spacing
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** Long edge of a stored logo or signature. */
private const val STORED_EDGE = 600

/** Long edge of the picture shown for cropping: a crop of half of it still has the stored size. */
private const val PICKED_EDGE = 1200

/** Smallest side of the frame, as a part of the picture's side. */
private const val MIN_SIDE = 0.1f

/** The sides of the frame that a drag moves; none of them moves the whole frame. */
internal data class CropGrip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean)

/** The part of a picture to keep, as fractions (0 to 1) of its width and height. */
internal data class CropFrame(val left: Float = 0.1f, val top: Float = 0.1f, val right: Float = 0.9f, val bottom: Float = 0.9f) {
    /** What a touch at ([x], [y]) takes hold of, sides within the reach first; null when it is away from the frame. */
    fun grab(x: Float, y: Float, reachX: Float, reachY: Float): CropGrip? {
        if (x < left - reachX || x > right + reachX || y < top - reachY || y > bottom + reachY) return null
        // A third of the frame at most, so that the middle of a small frame still moves it.
        val insideX = minOf(reachX, (right - left) / 3)
        val insideY = minOf(reachY, (bottom - top) / 3)
        return CropGrip(x < left + insideX, y < top + insideY, x > right - insideX, y > bottom - insideY)
    }

    /** The frame after a drag by ([dx], [dy]): always inside the picture and never smaller than [MIN_SIDE]. */
    fun drag(grip: CropGrip, dx: Float, dy: Float): CropFrame {
        if (grip == CropGrip(left = false, top = false, right = false, bottom = false)) {
            val mx = dx.coerceAtMost(1f - right).coerceAtLeast(-left)
            val my = dy.coerceAtMost(1f - bottom).coerceAtLeast(-top)
            return CropFrame(left + mx, top + my, right + mx, bottom + my)
        }
        return CropFrame(
            left = if (grip.left) (left + dx).coerceAtMost(right - MIN_SIDE).coerceAtLeast(0f) else left,
            top = if (grip.top) (top + dy).coerceAtMost(bottom - MIN_SIDE).coerceAtLeast(0f) else top,
            right = if (grip.right) (right + dx).coerceAtLeast(left + MIN_SIDE).coerceAtMost(1f) else right,
            bottom = if (grip.bottom) (bottom + dy).coerceAtLeast(top + MIN_SIDE).coerceAtMost(1f) else bottom,
        )
    }

    /** The frame in pixels of a [width] x [height] picture: inside it and at least one pixel each way. */
    fun pixels(width: Int, height: Int): IntRect {
        val l = (left * width).roundToInt().coerceIn(0, width - 1)
        val t = (top * height).roundToInt().coerceIn(0, height - 1)
        return IntRect(l, t, (right * width).roundToInt().coerceIn(l + 1, width), (bottom * height).roundToInt().coerceIn(t + 1, height))
    }

    companion object {
        val WHOLE = CropFrame(0f, 0f, 1f, 1f)
    }
}

/** [rect] of [image] as a PNG, scaled down to [maxEdgePx] if it is larger; transparent parts stay transparent. */
internal expect fun cropImage(image: LogoImage, rect: IntRect, maxEdgePx: Int): LogoImage

/** Lets the user choose a picture and crop it; [ImageCropDialog] asks for the frame. */
internal class ImageCropper {
    class Request(val bitmap: ImageBitmap, val answer: CompletableDeferred<CropFrame?>)

    var request by mutableStateOf<Request?>(null)
        private set

    /** The cropped picture; null if cancelled. */
    suspend fun pick(container: AppContainer): LogoImage? {
        val image = container.platform.pickImage(PICKED_EDGE) ?: return null
        val bitmap = withContext(Dispatchers.Default) { decodeImageBitmap(image.bytes) }
        val frame = if (bitmap == null) CropFrame.WHOLE else ask(bitmap) ?: return null
        return withContext(Dispatchers.Default) { cropImage(image, frame.pixels(image.widthPx, image.heightPx), STORED_EDGE) }
    }

    private suspend fun ask(bitmap: ImageBitmap): CropFrame? {
        val answer = CompletableDeferred<CropFrame?>()
        request = Request(bitmap, answer)
        try {
            return answer.await()
        } finally {
            request = null
        }
    }
}

/** The crop step of [cropper], shown while it waits for a frame. */
@Composable
internal fun ImageCropDialog(cropper: ImageCropper, title: String) {
    val request = cropper.request ?: return
    var frame by remember(request) { mutableStateOf(CropFrame()) }
    AlertDialog(
        onDismissRequest = { request.answer.complete(null) },
        title = { Text(stringResource(Res.string.img_crop_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(Res.string.img_crop_hint))
                CropArea(request.bitmap, title, frame) { frame = it }
            }
        },
        confirmButton = { TextButton(onClick = { request.answer.complete(frame) }) { Text(stringResource(Res.string.img_crop)) } },
        dismissButton = {
            TextButton(onClick = { request.answer.complete(null) }) { Text(stringResource(Res.string.img_crop_cancel)) }
            TextButton(onClick = { request.answer.complete(CropFrame.WHOLE) }) { Text(stringResource(Res.string.img_crop_whole)) }
        },
    )
}

/** The picture on white, as on paper, with everything outside [frame] dimmed. */
@Composable
private fun CropArea(bitmap: ImageBitmap, title: String, frame: CropFrame, onChange: (CropFrame) -> Unit) {
    val current by rememberUpdatedState(frame)
    val line = MaterialTheme.colorScheme.primary
    Box(
        Modifier.heightIn(max = 320.dp).aspectRatio(bitmap.width / bitmap.height.toFloat()).background(Color.White)
            .pointerInput(bitmap) {
                val reach = 32.dp.toPx()
                var start = current
                var grip: CropGrip? = null
                var moved = Offset.Zero
                detectDragGestures(
                    onDragStart = { at ->
                        start = current
                        moved = Offset.Zero
                        grip = start.grab(at.x / size.width, at.y / size.height, reach / size.width, reach / size.height)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        // From where the drag began, so that the frame stays under the finger after it met an edge.
                        moved += amount
                        grip?.let { onChange(start.drag(it, moved.x / size.width, moved.y / size.height)) }
                    },
                )
            },
    ) {
        Image(bitmap, contentDescription = title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) {
            val l = frame.left * size.width
            val t = frame.top * size.height
            val r = frame.right * size.width
            val b = frame.bottom * size.height
            val dim = Color.Black.copy(alpha = 0.5f)
            drawRect(dim, Offset.Zero, Size(size.width, t))
            drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(dim, Offset(0f, t), Size(l, b - t))
            drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
            drawRect(line, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
            listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { drawCircle(line, 7.dp.toPx(), it) }
        }
    }
}
