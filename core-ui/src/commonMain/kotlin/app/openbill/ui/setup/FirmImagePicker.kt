package app.openbill.ui.setup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.openbill.ui.AppContainer
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.pdf.ImageKind
import app.openbill.ui.pdf.LogoImage
import app.openbill.ui.pdf.decodeImageBitmap
import app.openbill.ui.theme.Spacing
import app.openbill.ui.res.Res
import app.openbill.ui.res.img_choose_image
import app.openbill.ui.res.img_could_not_use_image
import app.openbill.ui.res.img_no
import app.openbill.ui.res.img_remove
import app.openbill.ui.res.img_removed
import app.openbill.ui.res.img_replace
import app.openbill.ui.res.img_saved
import app.openbill.ui.res.img_take_photo
import app.openbill.ui.res.img_unsupported_file
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Same look as [FirmImagePicker] for first-run setup: the image is held in memory until the firm exists. */
@Composable
fun PendingFirmImagePicker(
    container: AppContainer,
    image: LogoImage?,
    onChange: (LogoImage?) -> Unit,
    title: String,
    hint: String,
    maxEdgePx: Int = 600,
    /** Offers "Take photo" where the platform has a camera (item photos). */
    camera: Boolean = false,
    /** Asks for a crop after choosing (logo and signature). */
    crop: Boolean = false,
) {
    val cropper = remember { ImageCropper() }
    ImageCropDialog(cropper, title)
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var busy by remember { mutableStateOf(false) }
    fun use(source: suspend () -> LogoImage?) {
        busy = true
        scope.launch {
            runCatching { source() }
                .onSuccess { if (it != null) onChange(it) }
                .onFailure { messages?.show(getString(Res.string.img_could_not_use_image, it.message ?: getString(Res.string.img_unsupported_file))) }
            busy = false
        }
    }
    val bitmap = remember(image) { image?.let { runCatching { decodeImageBitmap(it.bytes) }.getOrNull() } }
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(bitmap, contentDescription = title, contentScale = ContentScale.Fit, modifier = Modifier.padding(6.dp))
            } else {
                Text(stringResource(Res.string.img_no, title.lowercase()), style = MaterialTheme.typography.labelSmall, color = Color(0xFF5B6569), textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = { use { if (crop) cropper.pick(container) else container.platform.pickImage(maxEdgePx) } }, enabled = !busy) { Text(stringResource(if (image == null) Res.string.img_choose_image else Res.string.img_replace)) }
                if (camera && container.platform.supportsCamera) {
                    OutlinedButton(onClick = { use { container.platform.captureImage(maxEdgePx) } }, enabled = !busy) { Text(stringResource(Res.string.img_take_photo)) }
                }
                if (image != null) TextButton(onClick = { onChange(null) }, enabled = !busy) { Text(stringResource(Res.string.img_remove)) }
            }
        }
    }
}

/**
 * Business logo or signature: preview with choose/replace (with a crop step) and remove. The image is stored
 * right away in app-private storage (not the database) and used by every invoice template.
 */
@Composable
fun FirmImagePicker(container: AppContainer, firmId: String, kind: ImageKind, title: String, hint: String) {
    val cropper = remember { ImageCropper() }
    ImageCropDialog(cropper, title)
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val version by container.invoiceStyles.imageVersion.collectAsState()
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(firmId, kind, version) {
        bitmap = runCatching { container.platform.loadFirmImage(firmId, kind)?.let { decodeImageBitmap(it.bytes) } }.getOrNull()
    }
    fun change(remove: Boolean) {
        busy = true
        scope.launch {
            runCatching {
                if (remove) {
                    container.platform.saveFirmImage(firmId, kind, null)
                    true
                } else {
                    val picked = cropper.pick(container)
                    if (picked != null) container.platform.saveFirmImage(firmId, kind, picked)
                    picked != null
                }
            }.onSuccess { changed ->
                if (changed) {
                    container.invoiceStyles.imageVersion.value++
                    messages?.show(if (remove) getString(Res.string.img_removed, title) else getString(Res.string.img_saved, title))
                }
            }.onFailure { messages?.show(getString(Res.string.img_could_not_use_image, it.message ?: getString(Res.string.img_unsupported_file))) }
            busy = false
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val b = bitmap
            if (b != null) {
                Image(b, contentDescription = title, contentScale = ContentScale.Fit, modifier = Modifier.padding(6.dp))
            } else {
                Text(stringResource(Res.string.img_no, title.lowercase()), style = MaterialTheme.typography.labelSmall, color = Color(0xFF5B6569), textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = { change(false) }, enabled = !busy) { Text(stringResource(if (bitmap == null) Res.string.img_choose_image else Res.string.img_replace)) }
                if (bitmap != null) TextButton(onClick = { change(true) }, enabled = !busy) { Text(stringResource(Res.string.img_remove)) }
            }
        }
    }
}
