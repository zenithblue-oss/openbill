package app.openbill.android

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.fragment.app.FragmentActivity
import app.openbill.ui.OpenBillApp
import app.openbill.ui.more.LocalBackupService
import android.view.WindowManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import app.openbill.ui.more.RecoveryFailedScreen
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.openbill.ui.components.ProgressOverlay
import app.openbill.ui.theme.OpenBillTheme
import kotlinx.coroutines.CompletableDeferred

class MainActivity : FragmentActivity() {
    private var pendingPick: CompletableDeferred<Uri?>? = null
    private var pendingCreate: CompletableDeferred<Uri?>? = null

    // Photo picker: no storage permission needed (Android 11+ native, backported via Play services).
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        pendingPick?.complete(uri)
        pendingPick = null
    }
    private var pendingPhoto: CompletableDeferred<android.graphics.Bitmap?>? = null
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        pendingPhoto?.complete(bitmap)
        pendingPhoto = null
    }
    private var pendingContact: CompletableDeferred<Uri?>? = null
    private val pickContact = registerForActivityResult(
        object : androidx.activity.result.contract.ActivityResultContract<Unit, Uri?>() {
            override fun createIntent(context: android.content.Context, input: Unit) =
                android.content.Intent(android.content.Intent.ACTION_PICK).setType(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
            override fun parseResult(resultCode: Int, intent: android.content.Intent?): Uri? =
                intent?.data.takeIf { resultCode == RESULT_OK }
        },
    ) { uri ->
        pendingContact?.complete(uri)
        pendingContact = null
    }
    private val createPdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        pendingCreate?.complete(uri)
        pendingCreate = null
    }

    private var pendingFile: CompletableDeferred<Uri?>? = null
    private val createFile = registerForActivityResult(
        object : ActivityResultContracts.CreateDocument("application/octet-stream") {
            override fun createIntent(context: android.content.Context, input: String) =
                super.createIntent(context, input).setType(
                    when (input.substringAfterLast('.').lowercase()) {
                        "csv" -> "text/csv"
                        "json" -> "application/json"
                        "xml" -> "text/xml"
                        "zip" -> "application/zip"
                        else -> "text/plain"
                    },
                )
        },
    ) { uri ->
        pendingFile?.complete(uri)
        pendingFile = null
    }

    private var pendingOpenFile: CompletableDeferred<Uri?>? = null
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingOpenFile?.complete(uri)
        pendingOpenFile = null
    }

    private var pendingPermission: CompletableDeferred<Boolean>? = null
    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingPermission?.complete(granted)
        pendingPermission = null
    }

    private var pendingBackupCreate: CompletableDeferred<Uri?>? = null
    private var pendingBackupOpen: CompletableDeferred<Uri?>? = null
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        pendingBackupCreate?.complete(uri)
        pendingBackupCreate = null
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingBackupOpen?.complete(uri)
        pendingBackupOpen = null
    }

    /** The app language (Settings > Appearance), saved in the UI preferences file; blank follows the system. */
    override fun attachBaseContext(base: android.content.Context) {
        val tag = base.getSharedPreferences("openbill_ui", android.content.Context.MODE_PRIVATE)
            .getString(app.openbill.ui.settings.AppLanguage.KEY, null).orEmpty()
        val system = android.content.res.Resources.getSystem().configuration.locales[0]
        val locale = if (tag.isEmpty()) system else java.util.Locale.forLanguageTag(tag)
        java.util.Locale.setDefault(locale)
        if (tag.isEmpty()) return super.attachBaseContext(base)
        val config = android.content.res.Configuration(base.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Business forms are not logins: stop password managers from offering to save
        // party names and GSTINs as credentials.
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val app = application as OpenBillApplication
        app.platformServices.attach(
            ActivityHooks(
                activity = this,
                pickImage = {
                    pendingPick?.complete(null)
                    val d = CompletableDeferred<Uri?>().also { pendingPick = it }
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    d.await()
                },
                createPdf = { name ->
                    pendingCreate?.complete(null)
                    val d = CompletableDeferred<Uri?>().also { pendingCreate = it }
                    createPdf.launch(name)
                    d.await()
                },
                createFile = { name ->
                    pendingFile?.complete(null)
                    val d = CompletableDeferred<Uri?>().also { pendingFile = it }
                    createFile.launch(name)
                    d.await()
                },
                openFile = { types ->
                    pendingOpenFile?.complete(null)
                    val d = CompletableDeferred<Uri?>().also { pendingOpenFile = it }
                    openFile.launch(types)
                    d.await()
                },
                requestPermission = { permission ->
                    if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        true
                    } else {
                        pendingPermission?.complete(false)
                        val d = CompletableDeferred<Boolean>().also { pendingPermission = it }
                        requestPermission.launch(permission)
                        d.await()
                    }
                },
                capturePhoto = {
                    pendingPhoto?.complete(null)
                    val d = CompletableDeferred<android.graphics.Bitmap?>().also { pendingPhoto = it }
                    // No camera app at all: report it rather than hang.
                    runCatching { takePhoto.launch(null) }.onFailure { pendingPhoto = null; d.complete(null); throw IllegalStateException("No camera app found") }
                    d.await()
                },
                pickPhoneContact = {
                    pendingContact?.complete(null)
                    val d = CompletableDeferred<Uri?>().also { pendingContact = it }
                    runCatching { pickContact.launch(Unit) }.onFailure { pendingContact = null; d.complete(null); throw IllegalStateException("No contacts app found") }
                    d.await()
                },
            ),
        )
        val backupService = AndroidBackupService(
            context = applicationContext,
            databaseName = OpenBillApplication.DATABASE_NAME,
            appVersion = app.platformServices.appVersion,
            closeDatabase = { app.database.close() },
            createDocument = { name ->
                pendingBackupCreate?.complete(null)
                val d = CompletableDeferred<Uri?>().also { pendingBackupCreate = it }
                createBackup.launch(name)
                d.await()
            },
            openDocument = {
                pendingBackupOpen?.complete(null)
                val d = CompletableDeferred<Uri?>().also { pendingBackupOpen = it }
                openBackup.launch(arrayOf("application/zip", "application/octet-stream"))
                d.await()
            },
        )
        setContent {
            var ready by remember { mutableStateOf(app.startUp.isCompleted) }
            LaunchedEffect(Unit) {
                app.startUp.await()
                ready = true
                if (savedInstanceState == null && app.isStarted) openLink(intent)
            }
            val failed = app.failedRecovery
            if (!ready) {
                OpenBillTheme { ProgressOverlay(app.startUpProgress.collectAsState().value, "Starting OpenBill") }
            } else if (failed != null) {
                OpenBillTheme { RecoveryFailedScreen(folder = failed.first, reason = failed.second) }
            } else {
                // With the app lock on, Recents and screenshots must not show what the lock hides.
                // Read here, not with `by`: a read only inside SideEffect does not recompose when the switch changes.
                val secure = app.container.appLock.enabled.collectAsState().value
                SideEffect {
                    if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                // Without this Back finishes the activity unless the launcher started it, and unsaved forms are lost.
                val locked by app.container.appLock.locked.collectAsState()
                BackHandler(enabled = locked) { moveTaskToBack(true) }
                CompositionLocalProvider(LocalBackupService provides backupService) {
                    OpenBillApp(
                        container = app.container,
                        backHandler = { enabled, onBack -> BackHandler(enabled = enabled, onBack = onBack) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if ((application as OpenBillApplication).isStarted) openLink(intent)
    }

    /** `openbill://` deep links; anything else (the launcher intent) is ignored. */
    private fun openLink(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        val text = intent.dataString ?: return
        val route = app.openbill.ui.nav.Route.fromLink(text) ?: return
        val container = (application as OpenBillApplication).container
        // A pairing link also carries its server and code to the sync screen.
        app.openbill.core.sync.PairingLink.parse(text)?.let { container.pendingPairing.value = it }
        container.pendingLink.value = route
    }

    // Null while the database is still starting up (the lock cannot be engaged yet).
    private fun appLock() = (application as OpenBillApplication).takeIf { it.isStarted }?.container?.appLock

    // App lock: relock after a minute away (short trips to a picker or share sheet do not count).
    override fun onStart() {
        super.onStart()
        // Deleted before the bill is shown, so a bill that crashes the app cannot do it again at the next start.
        app.openbill.ui.invoice.UnsavedBill.onForeground(runCatching { openBillFile.takeIf { it.exists() }?.readText() }.getOrNull())
        openBillFile.delete()
        appLock()?.onForeground(System.currentTimeMillis())
        // Back in the foreground: send what waited and fetch what others did.
        (application as OpenBillApplication).takeIf { it.isStarted }?.container?.sync?.kick()
    }

    /** The unsaved bill while the app is in the background; private to the app and never in a backup. */
    private val openBillFile get() = java.io.File(noBackupFilesDir, "open-bill")

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            val bill = app.openbill.ui.invoice.UnsavedBill.onBackground()
            runCatching { if (bill == null) openBillFile.delete() else openBillFile.writeText(bill) }
        }
        if (!isChangingConfigurations) appLock()?.onBackground(System.currentTimeMillis())
        // Leaving the failure screen ends the process, so opening the app again retries the recovery.
        if (!isChangingConfigurations && (application as OpenBillApplication).failedRecovery != null) Runtime.getRuntime().exit(0)
    }

    override fun onDestroy() {
        (application as OpenBillApplication).platformServices.detach(this)
        super.onDestroy()
    }
}
