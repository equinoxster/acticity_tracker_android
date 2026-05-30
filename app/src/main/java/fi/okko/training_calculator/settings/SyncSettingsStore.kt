package fi.okko.training_calculator.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import fi.okko.training_calculator.sync.SmbSyncService

class SyncSettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createPreferences(appContext)

    fun getSmbUsername(): String = prefs.getString(KEY_SMB_USERNAME, "") ?: ""

    fun getSmbHost(): String =
        prefs.getString(KEY_SMB_HOST, SmbSyncService.DEFAULT_SMB_HOST)?.ifBlank { SmbSyncService.DEFAULT_SMB_HOST }
            ?: SmbSyncService.DEFAULT_SMB_HOST

    fun setSmbUsername(username: String) {
        prefs.edit().putString(KEY_SMB_USERNAME, username).apply()
    }

    fun setSmbHost(host: String) {
        prefs.edit().putString(KEY_SMB_HOST, host).apply()
    }

    fun getSmbFolderName(): String = prefs.getString(KEY_SMB_FOLDER_NAME, "") ?: ""

    fun setSmbFolderName(folderName: String) {
        prefs.edit().putString(KEY_SMB_FOLDER_NAME, folderName).apply()
    }

    fun getSmbPassword(): String = prefs.getString(KEY_SMB_PASSWORD, "") ?: ""

    fun setSmbPassword(password: String) {
        prefs.edit().putString(KEY_SMB_PASSWORD, password).apply()
    }

    fun clearSyncCredentials() {
        prefs.edit()
            .remove(KEY_SMB_USERNAME)
            .remove(KEY_SMB_HOST)
            .remove(KEY_SMB_FOLDER_NAME)
            .remove(KEY_SMB_PASSWORD)
            .apply()
    }

    fun getLastSuccessfulSyncAt(): Long? {
        if (!prefs.contains(KEY_LAST_SUCCESSFUL_SYNC_AT)) return null
        return prefs.getLong(KEY_LAST_SUCCESSFUL_SYNC_AT, 0L)
    }

    fun setLastSuccessfulSyncAt(timestampMillis: Long) {
        prefs.edit().putLong(KEY_LAST_SUCCESSFUL_SYNC_AT, timestampMillis).apply()
    }

    private fun createPreferences(context: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            // Fallback keeps the app usable on devices where encrypted prefs cannot initialize.
            context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    companion object {
        private const val ENCRYPTED_PREFS_NAME = "sync_settings_secure"
        private const val FALLBACK_PREFS_NAME = "sync_settings_fallback"
        private const val KEY_SMB_USERNAME = "smb_username"
        private const val KEY_SMB_HOST = "smb_host"
        private const val KEY_SMB_FOLDER_NAME = "smb_folder_name"
        private const val KEY_SMB_PASSWORD = "smb_password"
        private const val KEY_LAST_SUCCESSFUL_SYNC_AT = "last_successful_sync_at"
    }
}



