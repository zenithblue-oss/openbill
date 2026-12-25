package app.openbill.ui

import app.openbill.ui.notify.ExportNotice
import app.openbill.ui.notify.InboxCategory
import app.openbill.ui.notify.InboxController
import app.openbill.ui.settings.InMemorySettingsStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExportNoticeTest {
    @Test
    fun backupNoticesFollowTheBackupsSwitch() {
        val store = InMemorySettingsStore()
        assertTrue(ExportNotice.backupsOn(store))
        InboxController(store).setEnabled(InboxCategory.BACKUP, false)
        assertFalse(ExportNotice.backupsOn(store))
    }

    @Test
    fun onlyDeviceStorageHasAFolderToShow() {
        val storage = "com.android.externalstorage.documents"
        assertEquals("primary:Documents/2026", ExportNotice.folderId(storage, "primary:Documents/2026/a.pdf"))
        assertEquals("1A2B-3C4D:", ExportNotice.folderId(storage, "1A2B-3C4D:a.pdf"))
        assertNull(ExportNotice.folderId("com.example.cloud", "primary:Documents/a.pdf"))
        assertNull(ExportNotice.folderId(null, "a.pdf"))
    }
}
