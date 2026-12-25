package app.openbill.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.openbill.ui.PlatformServices
import app.openbill.ui.invoice.InvoiceDocument
import app.openbill.ui.notify.ExportNotice
import app.openbill.ui.pdf.FontMetrics
import app.openbill.ui.pdf.ImageKind
import app.openbill.ui.pdf.InvoiceLayout
import app.openbill.ui.pdf.LogoImage
import app.openbill.ui.pdf.PdfAction
import app.openbill.ui.pdf.PdfBoxPainter
import app.openbill.ui.pdf.PdfFonts
import app.openbill.ui.settings.KEY_SILENT_PRINT
import app.openbill.ui.settings.KEY_SILENT_PRINTER
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.print.PrinterJob
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CompletableFuture
import javax.print.PrintService
import javax.print.PrintServiceLookup
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.pdfbox.printing.PDFPageable
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

internal class DesktopPlatformServices(private val dataDir: File) : PlatformServices {
    /**
     * Whether the app lock is on now; set once the container exists. Native dialogs stay usable above the lock screen,
     * so what one returns while locked counts as cancelled.
     */
    @Volatile
    var isLocked: () -> Boolean = { false }

    override val isDebugBuild: Boolean = System.getProperty("openbill.debug") == "true"
    // jpackage launchers (the installed .msi/.exe/.deb/AppImage builds) set this property;
    // only `gradlew run` falls back to "dev".
    override val appVersion: String = System.getProperty("jpackage.app-version")?.takeIf { it.isNotBlank() } ?: "dev"
    override val deviceInfo: String
        get() = "${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}; " +
            "database schema ${app.openbill.core.database.OPENBILL_DATABASE_VERSION}"

    override val pdfFontMetrics: FontMetrics get() = PdfFonts.metrics

    // The app language is the JVM default locale: Compose resources and the platform follow it.
    private val systemLocale: java.util.Locale = java.util.Locale.getDefault()
    init { applyLanguage(app.openbill.ui.settings.AppLanguage.read(settingsStore)) }
    override fun applyLanguage(language: app.openbill.ui.settings.AppLanguage) {
        java.util.Locale.setDefault(if (language.tag.isEmpty()) systemLocale else java.util.Locale.forLanguageTag(language.tag))
    }

    override val supportsUpdateCheck: Boolean get() = true

    override suspend fun httpGet(url: String): String? = withContext(Dispatchers.IO) {
        val client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10))
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build()
        val request = java.net.http.HttpRequest.newBuilder(java.net.URI(url)).timeout(java.time.Duration.ofSeconds(15))
            .header("Accept", "application/vnd.github+json").header("User-Agent", "OpenBill/$appVersion").build()
        client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).takeIf { it.statusCode() == 200 }?.body()
    }

    override suspend fun invoicePdfAction(document: InvoiceDocument, layout: InvoiceLayout, action: PdfAction): String? {
        val msg = pdfAction(document.fileStem, "${document.title} ${document.number}", layout, action) ?: return null
        if (action != PdfAction.SHARE && action != PdfAction.IMAGE) return msg
        shareText("Summary", document.shareSummary())
        return "$msg; summary copied to the clipboard"
    }

    override suspend fun pdfAction(fileName: String, layout: InvoiceLayout, action: PdfAction): String? =
        pdfAction(fileName, fileName, layout, action)

    private suspend fun pdfAction(stem: String, title: String, layout: InvoiceLayout, action: PdfAction): String? = when (action) {
        // Desktop has no share sheet: "Share" saves the file and reveals it for attaching.
        PdfAction.SHARE, PdfAction.SAVE -> {
            val bytes = withContext(Dispatchers.Default) { PdfBoxPainter.toPdf(layout) }
            val target = withContext(Dispatchers.IO) { chooseSaveFile("$stem.pdf") }
            if (target == null) {
                null // user cancelled
            } else {
                withContext(Dispatchers.IO) {
                    target.parentFile?.mkdirs()
                    // Write atomically so an interrupted export never leaves a truncated PDF.
                    val tmp = File(target.parentFile, target.name + ".tmp")
                    tmp.writeBytes(bytes)
                    java.nio.file.Files.move(
                        tmp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    )
                    revealInFolder(target)
                }
                "Saved ${target.name}".also { notifyOs(it, target) }
            }
        }
        PdfAction.IMAGE -> {
            val target = withContext(Dispatchers.IO) { chooseSaveFile("$stem.png") }
            if (target == null) {
                null
            } else {
                // One file per page, next to the chosen one: name.png, name-page2.png, ...
                val files = layout.pages.indices.map { i -> if (i == 0) target else File(target.parentFile, "${target.nameWithoutExtension}-page${i + 1}.png") }
                withContext(Dispatchers.IO) {
                    files.forEachIndexed { i, file -> ImageIO.write(PdfBoxPainter.preview(layout, i, 1240), "png", file) }
                    revealInFolder(target)
                }
                "Saved ${files.joinToString { it.name }}".also { notifyOs(it, target) }
            }
        }
        PdfAction.PRINT -> withContext(Dispatchers.IO) {
            PdfBoxPainter.document(layout, subsetFonts = false).use { doc ->
                val job = PrinterJob.getPrinterJob()
                job.jobName = title
                job.setPageable(PDFPageable(doc))
                val silent = silentPrinter()?.also { job.printService = it }
                if (silent != null || (job.printDialog() && !isLocked())) {
                    job.print()
                    "Sent to ${job.printService?.name ?: "the printer"}"
                } else {
                    null
                }
            }
        }
        PdfAction.OPEN -> withContext(Dispatchers.IO) {
            val dir = File(System.getProperty("java.io.tmpdir"), "openbill-pdf").apply { mkdirs() }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
            val file = File(dir, "$stem.pdf")
            file.writeBytes(PdfBoxPainter.toPdf(layout))
            val opened = runCatching {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(file)
                } else {
                    ProcessBuilder("xdg-open", file.absolutePath).start()
                }
            }.isSuccess
            if (opened) null else "No PDF viewer found. The file is at ${file.absolutePath}"
        }
    }

    override val supportsBulkPdf: Boolean get() = true
    override val supportsSilentPrint: Boolean get() = true

    override suspend fun printers(): List<String> = withContext(Dispatchers.IO) { PrintServiceLookup.lookupPrintServices(null, null).map { it.name } }

    override val supportsThermalPrint: Boolean get() = true

    // Windows lists print services only: COM-port receipt printers are installed as Windows printers.
    override suspend fun thermalPrinters(): List<String> = withContext(Dispatchers.IO) {
        val services = printers()
        if (System.getProperty("os.name").startsWith("Windows")) return@withContext services
        services +
            File("/dev").listFiles { f -> Regex("ttyUSB\\d+|ttyACM\\d+|rfcomm\\d+").matches(f.name) }.orEmpty().map { it.path }.sorted() +
            File("/dev/usb").listFiles { f -> f.name.startsWith("lp") }.orEmpty().map { it.path }.sorted()
    }

    override suspend fun thermalPrint(printer: String, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        if (printer.startsWith("/dev/")) {
            val baud = settingsStore.getString(app.openbill.ui.settings.KEY_THERMAL_BAUD).orEmpty()
            if (baud.isNotEmpty() && !printer.startsWith("/dev/usb/")) {
                val stty = ProcessBuilder("stty", "-F", printer, baud, "raw", "-echo").redirectErrorStream(true).start()
                val out = stty.inputStream.bufferedReader().readText()
                check(stty.waitFor() == 0) { "Could not set $baud baud on $printer: ${out.trim()}" }
            }
            File(printer).outputStream().use { it.write(bytes) }
        } else {
            val service = PrintServiceLookup.lookupPrintServices(null, null).firstOrNull { it.name == printer } ?: error("$printer is not available")
            service.createPrintJob().print(javax.print.SimpleDoc(bytes, javax.print.DocFlavor.BYTE_ARRAY.AUTOSENSE, null), null)
        }
        "Sent to $printer"
    }

    /** The chosen or default printer when silent print is on; null means show the print dialog. */
    private fun silentPrinter(): PrintService? =
        if (settingsStore.getString(KEY_SILENT_PRINT) != "true") null
        else choosePrinter(
            settingsStore.getString(KEY_SILENT_PRINTER).orEmpty(),
            { PrintServiceLookup.lookupPrintServices(null, null).toList() },
            { it.name },
            { PrintServiceLookup.lookupDefaultPrintService() },
        )

    override suspend fun bulkPdf(pdfs: List<Pair<String, suspend () -> InvoiceLayout>>, print: Boolean, onProgress: (Int) -> Unit): String? {
        // One dialog up front (folder or printer); then a sequential loop with per-invoice failures.
        val dir = if (print) null else withContext(Dispatchers.IO) { chooseFolder() } ?: return null
        val printer = if (print) withContext(Dispatchers.IO) { silentPrinter() ?: PrinterJob.getPrinterJob().takeIf { it.printDialog() && !isLocked() }?.printService } ?: return null else null
        val failed = mutableListOf<String>()
        pdfs.forEachIndexed { i, (stem, render) ->
            currentCoroutineContext().ensureActive()
            runCatching {
                val layout = render()
                withContext(Dispatchers.IO) {
                    if (dir != null) {
                        val tmp = File(dir, "$stem.pdf.tmp")
                        tmp.writeBytes(PdfBoxPainter.toPdf(layout))
                        java.nio.file.Files.move(tmp.toPath(), File(dir, "$stem.pdf").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    } else {
                        PdfBoxPainter.document(layout, subsetFonts = false).use { doc ->
                            val job = PrinterJob.getPrinterJob()
                            job.printService = printer
                            job.jobName = stem
                            job.setPageable(PDFPageable(doc))
                            job.print()
                        }
                    }
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else failed += stem }
            onProgress(i + 1)
        }
        val saved = dir?.let { File(it, "${pdfs.firstOrNull()?.first}.pdf") }?.takeIf { it.isFile }
        saved?.let(::revealInFolder)
        val done = pdfs.size - failed.size
        val head = if (print) "Sent $done to the printer" else "Saved $done PDFs to ${dir!!.name}"
        val msg = if (failed.isEmpty()) head else "$head; failed: ${failed.joinToString()}"
        notifyOs(msg, saved) // the caller's snackbar shows msg too, covering desktops without a tray
        return msg
    }

    private var trayIcon: java.awt.TrayIcon? = null

    /** The file of the newest notification; clicking the notification shows it in its folder. */
    @Volatile
    private var notifiedFile: File? = null

    /** [notifyOs] for a backup, unless the "Backups" notifications are off. */
    fun notifyBackup(text: String, file: File) {
        if (ExportNotice.backupsOn(settingsStore)) notifyOs(text, file)
    }

    /** OS notification through the system tray, when the desktop has one. Clicking it shows [file] in its folder. */
    private fun notifyOs(text: String, file: File?) = runCatching {
        if (!java.awt.SystemTray.isSupported()) return@runCatching
        notifiedFile = file
        val icon = trayIcon ?: java.awt.TrayIcon(
            Frame.getFrames().firstNotNullOfOrNull { it.iconImage } ?: BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB),
            "OpenBill",
        ).apply {
            isImageAutoSize = true
            addActionListener { notifiedFile?.let { revealInFolder(it) } }
            java.awt.SystemTray.getSystemTray().add(this)
        }.also { trayIcon = it }
        icon.displayMessage("OpenBill", text, java.awt.TrayIcon.MessageType.INFO)
    }

    private fun chooseFolder(): File? {
        val result = CompletableFuture<File?>()
        EventQueue.invokeLater {
            runCatching {
                val chooser = javax.swing.JFileChooser(File(System.getProperty("user.home")))
                chooser.dialogTitle = "Export invoice PDFs to folder"
                chooser.fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                val owner = Frame.getFrames().firstOrNull { it.isVisible }
                result.complete(if (chooser.showSaveDialog(owner) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile else null)
            }.onFailure { result.completeExceptionally(it) }
        }
        return result.get()?.takeUnless { isLocked() }
    }

    override suspend fun saveTextFile(fileName: String, text: String): String? = saveFile(fileName, text.toByteArray(Charsets.UTF_8))

    override suspend fun saveFile(fileName: String, bytes: ByteArray): String? {
        val target = withContext(Dispatchers.IO) { chooseSaveFile(fileName) } ?: return null
        withContext(Dispatchers.IO) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeBytes(bytes)
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            revealInFolder(target)
        }
        return "Saved ${target.name}".also { notifyOs(it, target) }
    }

    override suspend fun saveStream(fileName: String, write: suspend (sink: (ByteArray) -> Unit) -> Unit): String? {
        val target = withContext(Dispatchers.IO) { chooseSaveFile(fileName) } ?: return null
        withContext(Dispatchers.IO) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            try {
                tmp.outputStream().buffered().use { out -> write(out::write) }
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } finally {
                tmp.delete()
            }
            revealInFolder(target)
        }
        return "Saved ${target.name}".also { notifyOs(it, target) }
    }

    /**
     * No share sheet on desktop: the files go to Documents/OpenBill exports, whose folder is opened.
     * For [email] a mail draft opens too; mailto links cannot carry attachments, so the user
     * attaches the files from the opened folder.
     */
    override suspend fun shareFiles(subject: String, files: List<Pair<String, ByteArray>>, email: Boolean): String? = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext "Nothing to share"
        val docs = File(System.getProperty("user.home"), "Documents").takeIf { it.isDirectory } ?: File(System.getProperty("user.home"))
        val dir = File(docs, "OpenBill exports").apply { mkdirs() }
        val written = files.map { (name, bytes) -> File(dir, name).apply { writeBytes(bytes) } }
        revealInFolder(written.first())
        notifyOs("Saved ${written.joinToString { it.name }}", written.first())
        if (!email) return@withContext "Saved ${written.size} file(s) to ${dir.absolutePath}"
        fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        val body = "Please find attached:\n" + written.joinToString("\n") { it.name } + "\n"
        val mailed = runCatching {
            val uri = java.net.URI("mailto:?subject=${enc(subject)}&body=${enc(body)}")
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) Desktop.getDesktop().mail(uri)
            else ProcessBuilder("xdg-open", uri.toString()).start()
        }.isSuccess
        if (mailed) "Mail draft opened; attach the file(s) from ${dir.absolutePath}" else "No mail app found. The file(s) are in ${dir.absolutePath}"
    }

    /**
     * Email: the PDF is saved where the user chooses (cancel stops), then a mail draft opens with
     * [to], subject and body (mailto cannot attach, so the folder is revealed for attaching).
     * SMS: desktop has none, so the text goes to the clipboard.
     */
    override suspend fun composeMessage(email: Boolean, to: String?, subject: String, text: String, pdf: Pair<String, InvoiceLayout>?): String? {
        if (!email) return shareText(subject, text)
        val saved = pdf?.let { (stem, layout) -> pdfAction(stem, stem, layout, PdfAction.SAVE) ?: return null }
        fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        val mailed = withContext(Dispatchers.IO) {
            runCatching {
                val uri = java.net.URI("mailto:${enc(to?.trim().orEmpty())}?subject=${enc(subject)}&body=${enc(text)}")
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) Desktop.getDesktop().mail(uri)
                else ProcessBuilder("xdg-open", uri.toString()).start()
            }.isSuccess
        }
        return when {
            !mailed -> shareText(subject, text).let { "No mail app found; the message was copied to the clipboard" + (saved?.let { s -> ". $s" } ?: "") }
            saved != null -> "Mail draft opened; attach the PDF ($saved)"
            else -> "Mail draft opened"
        }
    }

    /** Desktop has no share sheet: the text goes to the clipboard for pasting into WhatsApp Web or mail. */
    override suspend fun shareText(subject: String, text: String): String? {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
        return "$subject copied to the clipboard"
    }

    override suspend fun renderPagePreview(layout: InvoiceLayout, pageIndex: Int, widthPx: Int): ImageBitmap? =
        withContext(Dispatchers.Default) { PdfBoxPainter.preview(layout, pageIndex, widthPx).toComposeImageBitmap() }

    override suspend fun pickImage(maxEdgePx: Int): LogoImage? {
        val file = withContext(Dispatchers.IO) { chooseOpenFile("Choose an image (PNG or JPG)", "png", "jpg", "jpeg") } ?: return null
        return withContext(Dispatchers.IO) { readImage(file, maxEdgePx) }
    }

    private fun imageFile(firmId: String, kind: ImageKind): File {
        val safe = firmId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(File(dataDir, "logos"), if (kind == ImageKind.LOGO) "$safe.png" else "$safe-signature.png")
    }

    override suspend fun loadFirmImage(firmId: String, kind: ImageKind): LogoImage? = withContext(Dispatchers.IO) {
        val f = imageFile(firmId, kind)
        if (!f.isFile) return@withContext null
        val bytes = f.readBytes()
        val img = ImageIO.read(bytes.inputStream()) ?: return@withContext null
        LogoImage(bytes, img.width, img.height)
    }

    override suspend fun saveFirmImage(firmId: String, kind: ImageKind, image: LogoImage?) = withContext(Dispatchers.IO) {
        val f = imageFile(firmId, kind)
        if (image == null) {
            f.delete()
        } else {
            f.parentFile.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(image.bytes)
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        Unit
    }

    private val attachmentStore = app.openbill.core.backup.AttachmentStore(desktopDataLocation(dataDir).attachmentDirs.getValue("attachments"))
    override val supportsAttachments: Boolean get() = true
    override suspend fun attachments(ownerId: String): List<String> = withContext(Dispatchers.IO) { attachmentStore.list(ownerId) }
    override suspend fun deleteAttachment(ownerId: String, name: String) = withContext(Dispatchers.IO) { attachmentStore.delete(ownerId, name) }
    override suspend fun deleteAllAttachments(ownerId: String) = withContext(Dispatchers.IO) { attachmentStore.deleteAll(ownerId) }
    override suspend fun attachmentBytes(ownerId: String, name: String): ByteArray? = withContext(Dispatchers.IO) { runCatching { attachmentStore.file(ownerId, name).readBytes() }.getOrNull() }

    override suspend fun addAttachment(ownerId: String): String? = withContext(Dispatchers.IO) {
        val file = chooseOpenFile("Attach an image or PDF", "png", "jpg", "jpeg", "webp", "pdf") ?: return@withContext null
        "Attached " + file.inputStream().use { attachmentStore.add(ownerId, file.name, it) }
    }

    override suspend fun openAttachment(ownerId: String, name: String): String? = withContext(Dispatchers.IO) {
        val file = attachmentStore.file(ownerId, name)
        val opened = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(file)
            else ProcessBuilder("xdg-open", file.absolutePath).start()
        }.isSuccess
        if (opened) null else "No app can open $name. The file is at ${file.absolutePath}"
    }

    override suspend fun openTextFile(): String? =
        withContext(Dispatchers.IO) { chooseOpenFile("Choose a CSV or vCard file", "csv", "txt", "vcf")?.readText() }

    private fun chooseOpenFile(title: String, vararg exts: String): File? {
        val result = CompletableFuture<File?>()
        EventQueue.invokeLater {
            runCatching {
                val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
                dialog.setFilenameFilter { _, name -> exts.any { name.lowercase().endsWith(".$it") } }
                if (System.getProperty("os.name").lowercase().contains("win")) dialog.file = exts.joinToString(";") { "*.$it" }
                dialog.directory = System.getProperty("user.home")
                dialog.isVisible = true
                val name = dialog.file
                val dir = dialog.directory
                result.complete(if (name == null || dir == null) null else File(dir, name))
            }.onFailure { result.completeExceptionally(it) }
        }
        return result.get()?.takeUnless { isLocked() }
    }

    private fun chooseSaveFile(suggested: String): File? {
        val result = CompletableFuture<File?>()
        EventQueue.invokeLater {
            runCatching {
                // Owned by the app window so focus returns to it when the dialog closes; with no
                // owner the window was left without keyboard focus (Esc/Ctrl shortcuts dead).
                val owner = Frame.getFrames().firstOrNull { it.isVisible }
                val ext = suggested.substringAfterLast('.', "pdf")
                val dialog = FileDialog(owner, "Save ${ext.uppercase()}", FileDialog.SAVE)
                dialog.file = suggested
                val docs = File(System.getProperty("user.home"), "Documents")
                dialog.directory = (if (docs.isDirectory) docs else File(System.getProperty("user.home"))).absolutePath
                dialog.isVisible = true
                val name = dialog.file
                val dir = dialog.directory
                result.complete(if (name == null || dir == null) null else File(dir, if (name.endsWith(".$ext", true)) name else "$name.$ext"))
            }.onFailure { result.completeExceptionally(it) }
        }
        return result.get()?.takeUnless { isLocked() }
    }

    /** "Open containing folder": best effort, falls back to xdg-open for the parent directory. */
    private fun revealInFolder(file: File) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                Desktop.getDesktop().browseFileDirectory(file)
            } else if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file.parentFile)
            } else {
                ProcessBuilder("xdg-open", file.parentFile.absolutePath).start()
            }
        }
    }

    companion object {
        /** The printer named [chosen], or [default] when that is blank. A missing one is an error: the print must not come out elsewhere. */
        fun <P : Any> choosePrinter(chosen: String, all: () -> List<P>, name: (P) -> String, default: () -> P?): P =
            if (chosen.isEmpty()) default() ?: error("no default printer is set")
            else all().firstOrNull { name(it) == chosen } ?: error("the printer $chosen is not available; choose another one in More")

        /** Scales so the long edge is at most [maxEdge] px (never up) and encodes PNG, keeping transparency. */
        /** [file] upright and at most [maxEdge] long. A much larger picture is read in steps of several pixels, never as a whole. */
        fun readImage(file: File, maxEdge: Int): LogoImage {
            // Java's reader ignores the turn that phones store beside the pixels (EXIF, 1 to 8).
            val turn = runCatching { Codec.makeFromData(Data.makeFromBytes(file.readBytes())).use { it.encodedOrigin.ordinal } }.getOrDefault(1)
            val src = (ImageIO.createImageInputStream(file) ?: error("the file cannot be read")).use { stream ->
                val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: error("not a PNG or JPEG image")
                try {
                    reader.setInput(stream, true, true)
                    // Up to three times the wanted size is kept, for a smooth scale-down of thin signature lines.
                    val step = (maxOf(reader.getWidth(0), reader.getHeight(0)) + maxEdge * 3 - 1) / (maxEdge * 3)
                    reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) })
                } finally {
                    reader.dispose()
                }
            }
            return downscaleToPng(upright(src, turn), maxEdge)
        }

        private fun upright(src: BufferedImage, turn: Int): BufferedImage {
            val w = src.width.toDouble()
            val h = src.height.toDouble()
            val transform = when (turn) {
                2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, w, 0.0)
                3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, w, h)
                4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, h)
                5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
                6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, h, 0.0)
                7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, h, w)
                8 -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, w)
                else -> return src
            }
            val out = if (turn >= 5) BufferedImage(src.height, src.width, BufferedImage.TYPE_INT_ARGB) else BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            g.drawImage(src, transform, null)
            g.dispose()
            return out
        }

        fun downscaleToPng(src: BufferedImage, maxEdge: Int): LogoImage {
            val scale = minOf(1.0, maxEdge.toDouble() / maxOf(src.width, src.height))
            val w = maxOf(1, (src.width * scale).toInt())
            val h = maxOf(1, (src.height * scale).toInt())
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(src, 0, 0, w, h, null)
            g.dispose()
            val bytes = ByteArrayOutputStream().also { ImageIO.write(out, "png", it) }.toByteArray()
            return LogoImage(bytes, w, h)
        }
    }
}
