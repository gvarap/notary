package app.vara.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val compact: Boolean = false,
    val appLock: Boolean = false,
    val autoBackup: Boolean = false,
    val backupFolder: String? = null,
    val backupFolderName: String? = null,
    val encryptBackup: Boolean = false,
    val includeFiles: Boolean = true,
    val healthCheck: Boolean = true,
    val keepBackups: Int = 10,
    val lastBackupAt: Long = 0,
    val lastBackupError: String? = null,
    val lastChangeAt: Long = 0,
    val onThisDayOpen: Boolean = true,
    val lastShareTopic: Long = 0,
    val firstRunAt: Long = 0,
) {
    /**
     * True when changes have waited more than 3 days without a backup. A new install counts
     * from its first change, so the warning doesn't show on day one.
     */
    fun backupStale(now: Long): Boolean =
        healthCheck && lastChangeAt > lastBackupAt && now - maxOf(lastBackupAt, firstRunAt) > STALE_MS

    companion object {
        const val STALE_MS = 3L * 24 * 60 * 60 * 1000
    }
}

class SettingsRepo(private val context: Context) {
    private object K {
        val compact = booleanPreferencesKey("compact")
        val appLock = booleanPreferencesKey("app_lock")
        val autoBackup = booleanPreferencesKey("auto_backup")
        val backupFolder = stringPreferencesKey("backup_folder")
        val backupFolderName = stringPreferencesKey("backup_folder_name")
        val encryptBackup = booleanPreferencesKey("encrypt_backup")
        val includeFiles = booleanPreferencesKey("include_files")
        val healthCheck = booleanPreferencesKey("health_check")
        val keepBackups = intPreferencesKey("keep_backups")
        val lastBackupAt = longPreferencesKey("last_backup_at")
        val lastBackupError = stringPreferencesKey("last_backup_error")
        val lastChangeAt = longPreferencesKey("last_change_at")
        val onThisDayOpen = booleanPreferencesKey("on_this_day_open")
        val lastShareTopic = longPreferencesKey("last_share_topic")
        val firstRunAt = longPreferencesKey("first_run_at")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p -> p.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    private fun Preferences.toSettings() = AppSettings(
        compact = this[K.compact] ?: false,
        appLock = this[K.appLock] ?: false,
        autoBackup = this[K.autoBackup] ?: false,
        backupFolder = this[K.backupFolder],
        backupFolderName = this[K.backupFolderName],
        encryptBackup = this[K.encryptBackup] ?: false,
        includeFiles = this[K.includeFiles] ?: true,
        healthCheck = this[K.healthCheck] ?: true,
        keepBackups = this[K.keepBackups] ?: 10,
        lastBackupAt = this[K.lastBackupAt] ?: 0,
        lastBackupError = this[K.lastBackupError],
        lastChangeAt = this[K.lastChangeAt] ?: 0,
        onThisDayOpen = this[K.onThisDayOpen] ?: true,
        lastShareTopic = this[K.lastShareTopic] ?: 0,
        firstRunAt = this[K.firstRunAt] ?: 0,
    )

    suspend fun setCompact(v: Boolean) = context.dataStore.edit { it[K.compact] = v }
    suspend fun setAppLock(v: Boolean) = context.dataStore.edit { it[K.appLock] = v }
    suspend fun setAutoBackup(v: Boolean) = context.dataStore.edit { it[K.autoBackup] = v }
    suspend fun setEncryptBackup(v: Boolean) = context.dataStore.edit { it[K.encryptBackup] = v }
    suspend fun setIncludeFiles(v: Boolean) = context.dataStore.edit { it[K.includeFiles] = v }
    suspend fun setHealthCheck(v: Boolean) = context.dataStore.edit { it[K.healthCheck] = v }
    suspend fun setOnThisDayOpen(v: Boolean) = context.dataStore.edit { it[K.onThisDayOpen] = v }
    suspend fun setLastShareTopic(id: Long) = context.dataStore.edit { it[K.lastShareTopic] = id }

    suspend fun setBackupFolder(uri: String?, name: String?) = context.dataStore.edit {
        if (uri == null) it.remove(K.backupFolder) else it[K.backupFolder] = uri
        if (name == null) it.remove(K.backupFolderName) else it[K.backupFolderName] = name
    }

    suspend fun markBackupDone(at: Long) = context.dataStore.edit {
        it[K.lastBackupAt] = at
        it.remove(K.lastBackupError)
    }

    suspend fun markBackupFailed(message: String) = context.dataStore.edit { it[K.lastBackupError] = message }

    suspend fun markChanged(at: Long) = context.dataStore.edit {
        it[K.lastChangeAt] = at
        if (it[K.firstRunAt] == null) it[K.firstRunAt] = at
    }
}
