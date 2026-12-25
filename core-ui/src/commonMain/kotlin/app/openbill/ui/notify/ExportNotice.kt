package app.openbill.ui.notify

import app.openbill.ui.res.Res
import app.openbill.ui.res.notice_exports_channel
import app.openbill.ui.res.notice_show_in_folder
import app.openbill.ui.settings.SettingsStore
import org.jetbrains.compose.resources.getString

/** What the shells need for the operating system notification after a file was saved. */
object ExportNotice {
    /** Follows the "Backups" switch in More > Notifications; other exports have no switch. */
    fun backupsOn(store: SettingsStore): Boolean = InboxCategory.BACKUP !in InboxController(store).disabled()

    /**
     * Android: id of the folder that holds [documentId], for a file on the device storage or an SD card
     * ("primary:Documents/a.pdf" is in "primary:Documents"). Null for providers that show no folders.
     */
    fun folderId(authority: String?, documentId: String): String? =
        if (authority != "com.android.externalstorage.documents" || ':' !in documentId) null
        else documentId.substringBefore(':') + ":" + documentId.substringAfter(':').substringBeforeLast('/', "")

    suspend fun channelName(): String = getString(Res.string.notice_exports_channel)
    suspend fun showInFolder(): String = getString(Res.string.notice_show_in_folder)
}
