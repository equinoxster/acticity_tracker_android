package fi.okko.training_calculator.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import fi.okko.training_calculator.sync.SmbSyncService

class SyncSettingsStore(context: Context) {

    private val appContext = context.applicationContext

    // Lazy so Keystore/prefs disk IO happens on first read (off the composition
    // path), not when MainActivity builds the object graph.
    private val prefs: SharedPreferences by lazy { createPreferences(appContext) }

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

    // ── REST API settings ─────────────────────────────────────────────────────

    fun getRestApiUrl(): String = prefs.getString(KEY_REST_API_URL, "") ?: ""

    fun setRestApiUrl(url: String) {
        prefs.edit().putString(KEY_REST_API_URL, url).apply()
    }

    fun getAuthToken(): String = prefs.getString(KEY_AUTH_TOKEN, "") ?: ""

    fun setAuthToken(token: String) {
        prefs.edit().putString(KEY_AUTH_TOKEN, token).apply()
    }

    fun getLoggedInUsername(): String = prefs.getString(KEY_LOGGED_IN_USERNAME, "") ?: ""

    fun setLoggedInUsername(username: String) {
        prefs.edit().putString(KEY_LOGGED_IN_USERNAME, username).apply()
    }

    fun getLastSuccessfulRestSyncAt(): Long? {
        if (!prefs.contains(KEY_LAST_SUCCESSFUL_REST_SYNC_AT)) return null
        return prefs.getLong(KEY_LAST_SUCCESSFUL_REST_SYNC_AT, 0L)
    }

    fun setLastSuccessfulRestSyncAt(timestampMillis: Long) {
        prefs.edit().putLong(KEY_LAST_SUCCESSFUL_REST_SYNC_AT, timestampMillis).apply()
    }

    fun clearRestApiCredentials() {
        prefs.edit()
            .remove(KEY_REST_API_URL)
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_LOGGED_IN_USERNAME)
            .apply()
    }

    /** Logout: drop the session but keep the server URL for the next login. */
    fun clearAuthSession() {
        prefs.edit()
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_LOGGED_IN_USERNAME)
            .apply()
    }

    private fun createPreferences(context: Context): SharedPreferences {
        val encrypted = runCatching { createEncryptedPreferences(context) }
            // Keystore init also fails transiently (daemon busy right after boot, OEM
            // glitches); one plain retry absorbs those. The encrypted file is never
            // deleted: wiping it on what might be a transient error would permanently
            // destroy the stored credentials.
            .recoverCatching { createEncryptedPreferences(context) }
            .getOrNull()
            // Session-scoped fallback keeps the app usable when encrypted prefs cannot
            // initialize; values written here migrate into the encrypted store on the
            // next launch where it initializes again.
            ?: return context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        migrateFallbackInto(encrypted, context)
        return encrypted
    }

    private fun createEncryptedPreferences(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            ENCRYPTED_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /**
     * Moves any values written to the plaintext fallback (during a session where
     * encrypted init failed) into the encrypted store, then wipes the fallback so
     * no plaintext credentials linger on disk. Fallback values win: they were
     * entered while the encrypted store was unreadable, so they are the freshest.
     */
    @SuppressLint("ApplySharedPref")
    private fun migrateFallbackInto(encrypted: SharedPreferences, context: Context) {
        val fallback = context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        val entries = fallback.all
        if (entries.isEmpty()) return
        val editor = encrypted.edit()
        for ((key, value) in entries) {
            when (value) {
                is String -> editor.putString(key, value)
                is Long -> editor.putLong(key, value)
                is Int -> editor.putInt(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Float -> editor.putFloat(key, value)
            }
        }
        // commit() (not apply()) so the plaintext copy is only cleared once the
        // encrypted values are safely persisted.
        if (editor.commit()) {
            fallback.edit().clear().commit()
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
        // REST API
        private const val KEY_REST_API_URL = "rest_api_url"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_LOGGED_IN_USERNAME = "logged_in_username"
        private const val KEY_LAST_SUCCESSFUL_REST_SYNC_AT = "last_successful_rest_sync_at"
    }
}



