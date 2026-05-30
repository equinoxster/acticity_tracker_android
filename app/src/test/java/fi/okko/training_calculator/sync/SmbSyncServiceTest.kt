package fi.okko.training_calculator.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbSyncServiceTest {

    @Test
    fun build_smb_url_uses_host_and_user_inputs() {
        val url = SmbSyncService.buildSmbUrl(
            username = "workoutTr",
            host = "backup.local",
            folderName = "Workout_Tracker"
        )

        assertEquals("smb://workoutTr@backup.local/Workout_Tracker/", url)
    }

    @Test
    fun parse_smb_url_extracts_username_host_share_and_folder() {
        val parsed = SmbSyncService.parseSmbUrl("smb://workoutTr@kotinasse.local/Workout_Tracker/")

        assertEquals("workoutTr", parsed.username)
        assertEquals("kotinasse.local", parsed.host)
        assertEquals("Workout_Tracker", parsed.shareName)
        assertEquals("", parsed.folderPath)
    }

    @Test
    fun parse_smb_url_supports_nested_folder_path() {
        val parsed = SmbSyncService.parseSmbUrl("smb://user@server.local/shareName/sub/folder/")

        assertEquals("user", parsed.username)
        assertEquals("server.local", parsed.host)
        assertEquals("shareName", parsed.shareName)
        assertEquals("sub\\folder", parsed.folderPath)
    }

    @Test
    fun parse_smb_url_requires_smb_scheme() {
        assertThrows(IllegalArgumentException::class.java) {
            SmbSyncService.parseSmbUrl("https://workoutTr@${SmbSyncService.DEFAULT_SMB_HOST}/Workout_Tracker/")
        }
    }

    @Test
    fun select_backups_to_delete_keeps_three_newest_timestamped_files() {
        val names = listOf(
            "training_tracker_backup_20260101_101010.xml",
            "training_tracker_backup_20260101_101015.xml",
            "training_tracker_backup_20260101_101020.xml",
            "training_tracker_backup_20260101_101025.xml",
            "training_tracker_backup_20260101_101030.xml",
            "random_file.txt"
        )

        val toDelete = SmbSyncService.selectBackupsToDelete(names, maxBackupFileCount = 3)

        assertEquals(
            listOf(
                "training_tracker_backup_20260101_101015.xml",
                "training_tracker_backup_20260101_101010.xml"
            ),
            toDelete
        )
    }

    @Test
    fun build_backup_file_name_generates_supported_pattern() {
        val fileName = SmbSyncService.buildBackupFileName(1_700_000_000_000)

        assertTrue(SmbSyncService.isBackupFileName(fileName))
    }
}



