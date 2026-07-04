package fi.okko.training_calculator.sync

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    @Test
    fun build_backup_file_name_matches_pattern_in_non_ascii_digit_locale() {
        // "u-nu-arab" forces Arabic-Indic digits so the test fails if the formatter
        // uses the default locale instead of a pinned ASCII-digit locale.
        withDefaultLocale(Locale.forLanguageTag("ar-EG-u-nu-arab")) {
            val fileName = SmbSyncService.buildBackupFileName(1_700_000_000_000)

            assertTrue(SmbSyncService.isBackupFileName(fileName))
        }
    }

    @Test
    fun backup_file_name_round_trips_through_parser_in_non_ascii_digit_locale() {
        withDefaultLocale(Locale.forLanguageTag("ne-NP-u-nu-deva")) {
            val fileName = SmbSyncService.buildBackupFileName(1_700_000_000_000)

            assertEquals(1_700_000_000_000L, SmbSyncService.parseBackupTimestampMillis(fileName))
        }
    }

    private fun withDefaultLocale(locale: Locale, block: () -> Unit) {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(locale)
            block()
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun parse_backup_timestamp_returns_millis_for_valid_backup_name() {
        val millis = SmbSyncService.parseBackupTimestampMillis("training_tracker_backup_20260101_101030.xml")

        assertNotNull(millis)
    }

    @Test
    fun build_import_items_filters_invalid_names_and_orders_newest_first() {
        val items = SmbSyncService.buildImportItemsFromFileNames(
            listOf(
                "random_file.txt",
                "training_tracker_backup_20260101_101010.xml",
                "training_tracker_backup_20260101_101030.xml",
                "training_tracker_backup_20260101_101020.xml"
            )
        )

        assertEquals(3, items.size)
        assertEquals("training_tracker_backup_20260101_101030.xml", items[0].fileName)
        assertEquals("training_tracker_backup_20260101_101020.xml", items[1].fileName)
        assertEquals("training_tracker_backup_20260101_101010.xml", items[2].fileName)
    }

    @Test
    fun build_import_items_appends_index_for_duplicate_display_labels() {
        val items = SmbSyncService.buildImportItemsFromFileNames(
            listOf(
                "training_tracker_backup_20260101_101010.xml",
                "training_tracker_backup_20260101_101010.xml"
            )
        )

        assertEquals(2, items.size)
        assertTrue(items[1].displayLabel.endsWith("(#2)"))
    }
}



