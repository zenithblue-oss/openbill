package app.openbill.ui

import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.FinancialYear
import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.repository.Repositories
import app.openbill.core.domain.repository.VoucherRepository
import app.openbill.core.domain.usecase.CancelVoucher
import app.openbill.core.domain.usecase.PostVoucher
import app.openbill.core.domain.usecase.RestoreVoucher
import app.openbill.core.model.Ulid
import androidx.compose.ui.graphics.ImageBitmap
import app.openbill.ui.invoice.InvoiceDocument
import app.openbill.ui.invoice.isPurchaseSide
import app.openbill.ui.pdf.FontMetrics
import app.openbill.ui.pdf.ImageKind
import app.openbill.ui.pdf.InvoiceLayout
import app.openbill.ui.pdf.InvoiceStyleController
import app.openbill.ui.pdf.LogoImage
import app.openbill.ui.pdf.PdfAction
import app.openbill.ui.settings.AppearanceController
import app.openbill.ui.settings.OnboardingController
import app.openbill.ui.settings.SettingsStore
import app.openbill.ui.theme.defaultSettingsStore
import kotlin.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Platform services the shared UI needs but cannot implement itself. */
interface PlatformServices {
    /** True for debug builds; gates developer-only actions such as sample data. */
    val isDebugBuild: Boolean

    /**
     * Paints laid-out invoice pages to a PDF and runs [action] (share sheet or save dialog,
     * print dialog, save as, open in an external viewer). Returns a message for the user when
     * there is something to report (for example where the file was saved), else null.
     */
    suspend fun invoicePdfAction(document: InvoiceDocument, layout: InvoiceLayout, action: PdfAction): String?

    /** [invoicePdfAction] for other documents (such as barcode labels); [fileName] has no ".pdf". */
    suspend fun pdfAction(fileName: String, layout: InvoiceLayout, action: PdfAction): String?

    /** Text measurement with the bundled PDF fonts (Noto Sans), matching the PDF painter. */
    val pdfFontMetrics: FontMetrics

    /** Renders one laid-out page to an image [widthPx] wide, for template previews. */
    suspend fun renderPagePreview(layout: InvoiceLayout, pageIndex: Int, widthPx: Int): ImageBitmap?

    /**
     * Lets the user choose a PNG or JPEG (Android photo picker, desktop file dialog) and returns
     * it downscaled to at most [maxEdgePx] on the long edge and re-encoded as PNG; null if cancelled.
     */
    suspend fun pickImage(maxEdgePx: Int = 600): LogoImage?

    /** Firm images (logo, signature) kept in app-private storage, keyed by firm id. */
    suspend fun loadFirmImage(firmId: String, kind: ImageKind): LogoImage?

    /** Stores [image] for the firm, or deletes it when null. */
    suspend fun saveFirmImage(firmId: String, kind: ImageKind, image: LogoImage?)

    /**
     * Item photos share the firm images' folder ("logos/item-<id>.png"), so backups and their
     * checksums already carry them. Item ids are ULIDs, never clashing with a firm id.
     */
    suspend fun loadItemImage(itemId: String): LogoImage? = loadFirmImage("item-$itemId", ImageKind.LOGO)
    suspend fun saveItemImage(itemId: String, image: LogoImage?) = saveFirmImage("item-$itemId", ImageKind.LOGO, image)

    /** Android contacts picker: one contact's name and phone (no contacts permission; only the picked row is shared). */
    val supportsContactPicker: Boolean get() = false
    suspend fun pickContact(): app.openbill.core.domain.csv.Contact? = null

    /** Camera capture (Android); [captureImage] returns a downscaled PNG like [pickImage], or null if cancelled. */
    val supportsCamera: Boolean get() = false
    suspend fun captureImage(maxEdgePx: Int = 600): LogoImage? = null

    val appVersion: String

    /** Operating system, device model and database schema for the diagnostics export (no user data). */
    val deviceInfo: String get() = "unknown"

    /**
     * Shares plain text (payment reminders, statements) through the platform share sheet, where
     * WhatsApp and SMS pick it up; no network. Returns a message for the user, if any.
     */
    suspend fun shareText(subject: String, text: String): String? = "Sharing is not available here"

    /**
     * Saves a text export (CSV, JSON, XML) through the platform save dialog (SAF on Android, a file
     * dialog on desktop). Returns a message for the user, or null when cancelled.
     */
    suspend fun saveTextFile(fileName: String, text: String): String? = shareText(fileName, text)

    /** [saveTextFile] for binary files (report ZIPs). Returns a message, or null when cancelled. */
    suspend fun saveFile(fileName: String, bytes: ByteArray): String? = "Saving files is not available here"

    /**
     * [saveFile] for exports too large to hold in memory: [write] streams the content into the
     * chosen file through its sink. A failed write leaves no partial file. Null when cancelled.
     */
    suspend fun saveStream(fileName: String, write: suspend (sink: (ByteArray) -> Unit) -> Unit): String? = "Saving files is not available here"

    /**
     * Shares report files: the share sheet on Android ([email] limits it to mail apps); on desktop,
     * which has no share sheet, the files go to a folder that is opened, with a mail draft for [email].
     * Nothing is sent over the network by the app. Returns a message for the user, if any.
     */
    suspend fun shareFiles(subject: String, files: List<Pair<String, ByteArray>>, email: Boolean = false): String? = "Sharing files is not available here"

    /**
     * Opens the user's own SMS app ([email] false) or mail app with [to] and [text] filled in;
     * for email, [pdf] (file name and layout) is attached on Android, or saved next to the mail
     * draft on desktop. The user reviews and sends; the app sends nothing. Returns a message.
     */
    suspend fun composeMessage(email: Boolean, to: String?, subject: String, text: String, pdf: Pair<String, InvoiceLayout>? = null): String? = shareText(subject, text)

    /** Whether [composeMessage] can open an SMS app (Android). */
    val supportsSms: Boolean get() = false

    /** Lets the user choose a CSV or text file and returns its UTF-8 text; null if cancelled or unsupported. */
    suspend fun openTextFile(): String? = null

    /**
     * Bulk output of many invoices (desktop W and L). [pdfs] are rendered lazily in order; each
     * PDF is saved into one chosen folder, or every PDF goes to one printer chosen once. Failures
     * are per invoice; cancelling the calling coroutine stops the loop. Returns a summary for the
     * user, or null when the folder or printer dialog is cancelled.
     */
    suspend fun bulkPdf(pdfs: List<Pair<String, suspend () -> InvoiceLayout>>, print: Boolean, onProgress: (Int) -> Unit): String? = null
    val supportsBulkPdf: Boolean get() = false

    /**
     * Raw ESC/POS printing: [thermalPrinters] lists targets (Android: paired Bluetooth devices,
     * asking for the permission first; desktop: print services and serial ports) and
     * [thermalPrint] sends receipt bytes to one. Both return a message or the list for the user.
     */
    val supportsThermalPrint: Boolean get() = false
    suspend fun thermalPrinters(): List<String> = emptyList()
    suspend fun thermalPrint(printer: String, bytes: ByteArray): String? = null

    /** Desktop: Print can skip the dialog ([KEY_SILENT_PRINT]) and use the default printer or a chosen one of [printers]. */
    val supportsSilentPrint: Boolean get() = false
    suspend fun printers(): List<String> = emptyList()

    /**
     * Files attached to a voucher ([ownerId]), stored under the data directory and included in
     * backups. [addAttachment] asks for an image or PDF; it and [openAttachment] return a message.
     */
    val supportsAttachments: Boolean get() = false
    suspend fun attachments(ownerId: String): List<String> = emptyList()
    suspend fun addAttachment(ownerId: String): String? = null
    suspend fun openAttachment(ownerId: String, name: String): String? = null
    suspend fun attachmentBytes(ownerId: String, name: String): ByteArray? = null
    suspend fun deleteAttachment(ownerId: String, name: String) {}
    suspend fun deleteAllAttachments(ownerId: String) {}

    /** Android: fingerprint or face through androidx.biometric; true when the user passed. */
    val supportsBiometric: Boolean get() = false
    suspend fun biometricUnlock(): Boolean = false

    /**
     * Desktop: GET [url] as text, for the optional update check; null on any non-200 reply.
     * Android has no INTERNET permission, so it keeps [supportsUpdateCheck] false.
     */
    val supportsUpdateCheck: Boolean get() = false
    suspend fun httpGet(url: String): String? = null

    /** Per-device UI preferences (theme). Platforms override this with persistent storage. */
    val settingsStore: SettingsStore get() = defaultSettingsStore()

    /**
     * Makes [language] the locale of the app (already saved in [settingsStore]). Desktop sets the
     * JVM default locale; Android recreates its window so every string reloads.
     */
    fun applyLanguage(language: app.openbill.ui.settings.AppLanguage) {}
}

/** Manual dependency container. One instance per process. */
class AppContainer(
    val repositories: Repositories,
    val platform: PlatformServices,
    val clock: Clock = Clock.System,
    val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    /** The link to a sync server (docs/10-server.md); null where the shell has none (previews, tests). */
    val sync: app.openbill.core.sync.SyncManager? = null,
) {
    /** A pairing link (`openbill://pair?...` opened or scanned) waiting for the sync screen to take it. */
    val pendingPairing = kotlinx.coroutines.flow.MutableStateFlow<app.openbill.core.sync.PairingLink?>(null)

    val postVoucher = PostVoucher(repositories.vouchers)
    val cancelVoucher = CancelVoucher(repositories.vouchers)
    val restoreVoucher = RestoreVoucher(repositories.vouchers)

    /** Theme preferences, read once and persisted on change. */
    val appearance: AppearanceController by lazy { AppearanceController(platform.settingsStore) }

    /** App language (device setting; "System default" until chosen). */
    val language: app.openbill.ui.settings.LanguageController by lazy {
        app.openbill.ui.settings.LanguageController(platform.settingsStore, platform::applyLanguage)
    }

    /** Whether the first-run introduction was finished or skipped (device setting). */
    val onboarding: OnboardingController by lazy { OnboardingController(platform.settingsStore) }

    /** Optional PIN lock shown before any data (device setting). */
    val modules by lazy { app.openbill.ui.settings.ModulesController(platform.settingsStore) }
    val appLock by lazy { app.openbill.ui.settings.AppLockController(platform.settingsStore) }


    /** "New version" banner and its setting (device setting; on by default where supported). */
    val updates by lazy { app.openbill.ui.settings.UpdateController(platform.settingsStore, platform.supportsUpdateCheck) }

    /** Version whose "What's new" was last seen (device setting). */
    val whatsNew by lazy { app.openbill.ui.settings.WhatsNewController(platform.settingsStore) }

    /** Business switcher state (device setting). */
    val activeFirm by lazy { app.openbill.ui.settings.ActiveFirmController(platform.settingsStore) }

    /** Per-firm invoice template, accent and print options (device settings, not the database). */
    val invoiceStyles: InvoiceStyleController by lazy { InvoiceStyleController(platform.settingsStore) }

    /** In-app notifications inbox, its preferences and recent errors (device setting). */
    val inbox by lazy { app.openbill.ui.notify.InboxController(platform.settingsStore) }

    init {
        sync?.onError = { inbox.recordError(now(), app.openbill.ui.notify.ErrorCode.SYNC_RUN, it) }
    }

    /** A deep link (Android `openbill://` intent) waiting for the business shell to open it. */
    val pendingLink = kotlinx.coroutines.flow.MutableStateFlow<app.openbill.ui.nav.Route?>(null)

    /** Serializes first-run setup with default seeding so they never race. */
    val setupLock = Mutex()

    fun now(): Instant = clock.now()

    fun today(): LocalDate = clock.now().toLocalDateTime(timeZone).date

    fun newId(): String = Ulid.create(clock.now().toEpochMilliseconds()).toString()

    /** [PlatformServices.addAttachment] for users who may change the owner. */
    suspend fun addAttachment(ownerId: String): String? {
        repositories.vouchers.requireAttachmentAccess(ownerId)
        return platform.addAttachment(ownerId)
    }

    /** [PlatformServices.deleteAttachment] for users who may change the owner. */
    suspend fun deleteAttachment(ownerId: String, name: String) {
        repositories.vouchers.requireAttachmentAccess(ownerId)
        platform.deleteAttachment(ownerId, name)
    }
}

/** Refuses users who may not change the document, or else the party, that [ownerId] names. */
internal suspend fun VoucherRepository.requireAttachmentAccess(ownerId: String) {
    val type = findVoucher(ownerId)?.type
    Access.require(if (type == null) Permission.EDIT_PARTIES else Permission.CREATE_VOUCHERS)
    if (type?.isPurchaseSide() == true) Access.require(Permission.VIEW_PURCHASES)
}

/** The active business and its configuration, loaded once the firm exists. */
data class Session(
    val firm: Firm,
    val settings: FirmSettings,
    val financialYears: List<FinancialYear>,
) {
    fun financialYearFor(date: LocalDate): FinancialYear? =
        financialYears.firstOrNull { date >= it.startDate && date <= it.endDate }
}
