package app.openbill.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress
import app.openbill.core.model.STARTUP_BACKUP_STAGE
import app.openbill.core.model.STARTUP_MIGRATE_STAGE
import app.openbill.ui.components.ProgressOverlay
import app.openbill.ui.theme.OpenBillTheme
import app.openbill.core.sync.FileSyncStore
import app.openbill.core.sync.JvmSyncPlatform
import app.openbill.core.sync.LogosMediaFiles
import app.openbill.core.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import app.openbill.core.data.roomRepositories
import app.openbill.core.database.openBillDatabase
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import androidx.compose.runtime.CompositionLocalProvider
import app.openbill.ui.more.LocalBackupService
import app.openbill.ui.more.RecoveryFailedScreen
import app.openbill.ui.AppContainer
import app.openbill.ui.OpenBillApp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import app.openbill.ui.theme.BrandLogo
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import kotlin.system.exitProcess

/**
 * Portable mode (docs/07-desktop.md section 5): a `portable.flag` (or `openbill.portable`) file
 * beside the executable keeps all data in `openbill-data/` next to it. [exe] is the jpackage
 * launcher or, for an AppImage, the image itself (its mount is read-only).
 */
internal fun portableDataDir(exe: String? = System.getenv("APPIMAGE") ?: System.getProperty("jpackage.app-path")): File? {
    val dir = exe?.takeIf { it.isNotBlank() }?.let { File(it).absoluteFile.parentFile } ?: return null
    if (listOf("portable.flag", "openbill.portable").none { File(dir, it).isFile }) return null
    return File(dir, "openbill-data").apply { mkdirs() }
}

/** docs/07-desktop.md section 5: `${XDG_DATA_HOME:-$HOME/.local/share}/openbill` on Linux. */
internal fun dataDirectory(): File {
    System.getProperty("openbill.dataDir")?.takeIf { it.isNotBlank() }?.let { return File(it).apply { mkdirs() } }
    portableDataDir()?.let { return it }
    val os = System.getProperty("os.name").lowercase()
    val home = System.getProperty("user.home")
    val base = when {
        "win" in os -> System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "OpenBill") }
            ?: File(home, "AppData/Local/OpenBill")
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "openbill")
    }
    base.mkdirs()
    runCatching {
        if (!("win" in os)) java.nio.file.Files.setPosixFilePermissions(
            base.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"),
        )
    }
    // One-time migration from the pre-D1 location (~/.openbill).
    val db = File(base, "openbill.db")
    val legacy = File(home, ".openbill")
    if (!db.exists() && File(legacy, "openbill.db").exists()) {
        legacy.listFiles { f -> f.name.startsWith("openbill.db") && !f.name.endsWith(".lck") }
            ?.forEach { runCatching { it.copyTo(File(base, it.name)) } }
    }
    return base
}

/** Single-writer protection: a second launch exits with a message instead of corrupting the database. */
private fun acquireSingleInstanceLock(dataDir: File): FileChannel? {
    val channel = FileChannel.open(
        File(dataDir, "openbill.instance.lock").toPath(),
        StandardOpenOption.CREATE, StandardOpenOption.WRITE,
    )
    val lock = try {
        channel.tryLock()
    } catch (_: OverlappingFileLockException) {
        null
    }
    return if (lock != null) channel else null
}

/**
 * Fit the first window to the usable screen (AWT logical pixels == Compose dp on desktop).
 * Small or portrait screens (phones, phosh) start maximized; the explicit full-screen size
 * also covers X servers without a window manager, where MAXIMIZED_BOTH is ignored.
 */
internal fun initialWindowState(
    screen: Rectangle = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds,
): WindowState {
    val preferred = DpSize(1100.dp, 760.dp)
    if (screen.width < 1600 || screen.height < 1000 || screen.height > screen.width) {
        return WindowState(
            placement = WindowPlacement.Maximized,
            position = WindowPosition(screen.x.dp, screen.y.dp),
            size = DpSize(screen.width.dp, screen.height.dp),
        )
    }
    return WindowState(position = WindowPosition(Alignment.Center), size = preferred)
}

fun main() {
    val dataDir = dataDirectory()
    val lockChannel = acquireSingleInstanceLock(dataDir)
    if (lockChannel == null) {
        System.err.println("OpenBill is already running for data directory $dataDir; exiting.")
        exitProcess(1)
    }
    val platform = DesktopPlatformServices(dataDir)
    application {
        // Pre-migration backup and the Room migration run off the UI thread behind a progress screen.
        var started by remember { mutableStateOf<Pair<AppContainer, DesktopBackupService>?>(null) }
        var progress by remember { mutableStateOf<Progress?>(null) }
        // The folder and the reason when the data of an interrupted restore could not be put back. The database stays
        // closed then, because opening it would create an empty one; the next start tries again.
        var failedRecovery by remember { mutableStateOf<Pair<String, String>?>(null) }
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                failedRecovery = recoverInterruptedRestore(dataDir)
                if (failedRecovery == null) started = startUp(dataDir, platform) { progress = it }
            }
        }
        val windowState = remember { initialWindowState() }
        Window(
            onCloseRequest = ::exitApplication,
            title = "OpenBill",
            icon = rememberVectorPainter(BrandLogo.Mark),
            state = windowState,
        ) {
            window.minimumSize = Dimension(minOf(1024, windowState.size.width.value.toInt()), minOf(700, windowState.size.height.value.toInt()))
            failedRecovery?.let { (folder, reason) -> return@Window OpenBillTheme { RecoveryFailedScreen(folder, reason) } }
            val (container, backupService) = started ?: return@Window OpenBillTheme { ProgressOverlay(progress, "Starting OpenBill") }
            val lock = container.appLock
            androidx.compose.runtime.LaunchedEffect(Unit) {
                val events = java.awt.AWTEvent.KEY_EVENT_MASK or java.awt.AWTEvent.MOUSE_EVENT_MASK or java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK or java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK
                java.awt.Toolkit.getDefaultToolkit().addAWTEventListener({ lock.onActivity(System.currentTimeMillis()) }, events)
                while (true) {
                    kotlinx.coroutines.delay(10_000)
                    lock.checkIdle(System.currentTimeMillis())
                }
            }
            androidx.compose.runtime.LaunchedEffect(windowState.isMinimized) { if (windowState.isMinimized) lock.onMinimised() }
            // Back in front: send what waited and fetch what others did.
            androidx.compose.runtime.DisposableEffect(window, container) {
                val listener = object : java.awt.event.WindowAdapter() {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) = container.sync?.kick() ?: Unit
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            CompositionLocalProvider(LocalBackupService provides backupService) {
                OpenBillApp(container)
            }
        }
    }
}

/** Null when there was nothing to put back or it went well; otherwise the safety folder and the reason. */
private fun recoverInterruptedRestore(dataDir: File): Pair<String, String>? =
    runCatching { OpenBillBackup.recoverInterruptedRestore(desktopDataLocation(dataDir)) }.exceptionOrNull()?.let { e ->
        System.err.println("Recovery of an interrupted restore failed: $e")
        val folder = dataDir.listFiles { f -> f.name.startsWith("restore-safety-") }?.maxByOrNull { it.name } ?: dataDir
        folder.path to (e.message ?: e.toString())
    }

/** Opens the database: automatic pre-migration backup (docs/03-architecture.md section 14), then the migration itself. */
private fun startUp(dataDir: File, platform: DesktopPlatformServices, onProgress: OnProgress): Pair<AppContainer, DesktopBackupService> {
    runCatching {
        OpenBillBackup.backupBeforeMigration(desktopDataLocation(dataDir), File(dataDir, "backups"), OPENBILL_DATABASE_VERSION, platform.appVersion) { stage, done, total ->
            onProgress(Progress(STARTUP_BACKUP_STAGE, done, total))
        }
    }.onFailure { System.err.println("Pre-migration backup failed: ${it.message}") }
    val database = openBillDatabase(File(dataDir, "openbill.db").absolutePath)
    onProgress(Progress(STARTUP_MIGRATE_STAGE))
    val repositories = database.roomRepositories()
    runBlocking { repositories.firms.findFirm("") } // first query opens the database and runs pending migrations
    // Scheduled backup: on start, when the last automatic one is a day old; the newest 7 are kept.
    Thread {
        runCatching { OpenBillBackup.autoBackup(desktopDataLocation(dataDir), File(dataDir, "backups"), platform.appVersion) }
            .onFailure { System.err.println("Automatic backup failed: ${it.message}") }
    }.apply { isDaemon = true }.start()
    // Sync with a server (docs/10-server.md): background loop while the app runs; the token lives in a private file in the data directory.
    val os = System.getProperty("os.name").lowercase()
    val sync = SyncManager(
        database,
        FileSyncStore(File(dataDir, "sync.json")),
        JvmSyncPlatform(
            deviceName = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.take(64)?.ifBlank { null } ?: "Desktop",
            platformName = when {
                "win" in os -> "windows"
                "mac" in os -> "macos"
                else -> "linux"
            },
            databaseFile = File(dataDir, "openbill.db"),
            keepDir = File(dataDir, "backups"),
            closeDatabase = { database.close() },
            // The screen has already told the user to start OpenBill again.
            restartApp = { exitProcess(0) },
            media = LogosMediaFiles(File(dataDir, "logos"), File(dataDir, "sync-media.json")),
        ),
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )
    sync.start()
    sync.kick()
    val container = AppContainer(repositories, platform, sync = sync)
    platform.isLocked = { container.appLock.locked.value }
    return container to DesktopBackupService(dataDir, platform.appVersion, platform.isLocked, platform::notifyBackup) { database.close() }
}
