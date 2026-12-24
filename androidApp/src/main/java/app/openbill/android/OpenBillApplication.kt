package app.openbill.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import app.openbill.core.sync.FileSyncStore
import app.openbill.core.sync.JvmSyncPlatform
import app.openbill.core.sync.LogosMediaFiles
import app.openbill.core.sync.SyncManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import android.content.pm.ApplicationInfo
import app.openbill.core.data.roomRepositories
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.core.database.openBillDatabase
import java.io.File
import app.openbill.core.model.Progress
import app.openbill.core.model.STARTUP_BACKUP_STAGE
import app.openbill.core.model.STARTUP_MIGRATE_STAGE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import app.openbill.ui.AppContainer

class OpenBillApplication : Application() {
    val platformServices: AndroidPlatformServices by lazy {
        AndroidPlatformServices(
            context = this,
            isDebugBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            appVersion = runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrNull() ?: "dev",
        )
    }

    /** Manual DI root: one database and one container per process; open it only after [startUp] completes. */
    val database by lazy { openBillDatabase(this, DATABASE_NAME) }

    /** Start-up progress for the overlay (null before the first update). */
    val startUpProgress = MutableStateFlow<Progress?>(null)

    /**
     * Set when the data of an interrupted restore could not be put back: its folder and the reason. [container] must
     * not be touched then, because opening the database would create an empty one. The next process start tries again.
     */
    @Volatile
    var failedRecovery: Pair<String, String>? = null
        private set

    /** The database is open and [container] may be used. */
    val isStarted: Boolean get() = startUp.isCompleted && failedRecovery == null

    /**
     * Automatic pre-migration backup (docs/03-architecture.md section 14, best effort), then the first
     * query, which runs pending Room migrations. Off the main thread; MainActivity shows the overlay meanwhile.
     */
    val startUp: Deferred<Unit> by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            val location = androidDataLocation(this@OpenBillApplication, DATABASE_NAME)
            runCatching { OpenBillBackup.recoverInterruptedRestore(location) }.onFailure { e ->
                val folder = location.databaseFile.parentFile?.listFiles { f -> f.name.startsWith("restore-safety-") }?.maxByOrNull { it.name }
                failedRecovery = (folder ?: location.databaseFile.parentFile)?.path.orEmpty() to (e.message ?: e.toString())
                return@async
            }
            runCatching {
                OpenBillBackup.backupBeforeMigration(
                    location, File(filesDir, "backups"),
                    OPENBILL_DATABASE_VERSION, platformServices.appVersion,
                ) { _, done, total -> startUpProgress.value = Progress(STARTUP_BACKUP_STAGE, done, total) }
            }
            startUpProgress.value = Progress(STARTUP_MIGRATE_STAGE)
            container.repositories.firms.findFirm("")
            // Background sync (only while the app runs: no foreground service, section 6.3); sleeps until a server is connected.
            container.sync?.start()
            container.sync?.kick()
            Unit
        }
    }

    /** Sync with a server (docs/10-server.md): the connection and its token live in one private file next to the databases. */
    private val syncManager: SyncManager by lazy {
        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val platform = JvmSyncPlatform(
            deviceName = listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").take(64).ifBlank { "Android device" },
            platformName = "android",
            databaseFile = getDatabasePath(DATABASE_NAME),
            keepDir = File(filesDir, "backups"),
            closeDatabase = { database.close() },
            restartApp = {
                packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(Intent.makeRestartActivityTask(it.component)) }
                Runtime.getRuntime().exit(0)
            },
            metered = { connectivity.isActiveNetworkMetered },
            media = LogosMediaFiles(File(filesDir, "logos"), File(filesDir, "sync-media.json")),
        )
        SyncManager(database, FileSyncStore(File(filesDir, "sync.json")), platform, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }

    override fun onCreate() {
        super.onCreate()
        // Daily automatic backup into app storage; the newest 7 are kept (OpenBillBackup.autoBackup).
        startUp // begin immediately so the work overlaps process start
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "auto-backup", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build(),
        )
    }

    val container: AppContainer by lazy {
        AppContainer(repositories = database.roomRepositories(), platform = platformServices, sync = syncManager)
    }

    internal companion object {
        const val DATABASE_NAME = "openbill.db"
    }
}

/** Runs [OpenBillBackup.autoBackup]; it is a no-op when the last automatic backup is recent. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as OpenBillApplication
        return runCatching {
            OpenBillBackup.autoBackup(
                androidDataLocation(app, OpenBillApplication.DATABASE_NAME), File(app.filesDir, "backups"), app.platformServices.appVersion,
            )
        }.fold({ Result.success() }, { Result.retry() })
    }
}
