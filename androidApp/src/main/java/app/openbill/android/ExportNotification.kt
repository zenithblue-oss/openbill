package app.openbill.android

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.DocumentsContract
import app.openbill.ui.notify.ExportNotice

private const val CHANNEL = "exports"

/**
 * Notification that [text] (a saved file's message) is done, with "Show in folder" where the system can open the folder.
 * Android 13 and later show it only if notifications are allowed for the app; the app does not ask for that.
 */
@SuppressLint("NotificationPermission")
internal suspend fun notifyExport(context: Context, text: String, file: Uri) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    // The file is saved already: a notification that fails must not look like a failed export.
    runCatching {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, ExportNotice.channelName(), NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("OpenBill")
            .setContentText(text)
            .setAutoCancel(true)
        folderIntent(context, file)?.let {
            val open = PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_view)
            notification.setContentIntent(open).addAction(Notification.Action.Builder(icon, ExportNotice.showInFolder(), open).build())
        }
        manager.notify(1, notification.build())
    }
}

private fun folderIntent(context: Context, file: Uri): Intent? {
    if (!DocumentsContract.isDocumentUri(context, file)) return null
    val folder = ExportNotice.folderId(file.authority, DocumentsContract.getDocumentId(file))
    val intent = when {
        folder != null -> Intent(Intent.ACTION_VIEW).setDataAndType(DocumentsContract.buildDocumentUri(file.authority, folder), DocumentsContract.Document.MIME_TYPE_DIR)
        file.authority == "com.android.providers.downloads.documents" -> Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        else -> return null
    }
    return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).takeIf { it.resolveActivity(context.packageManager) != null }
}
