package app.vara.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.vara.core.backup.BackupManager
import app.vara.core.backup.BackupManifest
import app.vara.core.backup.BackupNames
import app.vara.core.backup.HtmlExport
import app.vara.core.store.VaraStore
import app.vara.core.backup.RestoreResult
import app.vara.data.SecretStore
import app.vara.data.SettingsRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

/** Backups on Android: to a folder the user picked (it can be a Google Drive folder), or to one file. */
class AndroidBackup(
    private val context: Context,
    private val manager: BackupManager,
    private val settings: SettingsRepo,
    private val secrets: SecretStore,
) {
    private val lock = Mutex()

    private fun password(encrypt: Boolean): CharArray? =
        if (encrypt) secrets.backupPassword() ?: throw IOException("Set a backup password first") else null

    /** Writes a new backup file into the chosen folder, checks it can be read back, and removes old ones. */
    suspend fun backupToFolder(): BackupManifest = lock.withLock {
        withContext(Dispatchers.IO) {
            val s = settings.current()
            val folderUri = s.backupFolder ?: throw IOException("Choose a backup folder first")
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(folderUri))
                ?.takeIf { it.canWrite() } ?: throw IOException("Notary can't write to the backup folder any more. Choose it again.")
            val name = BackupNames.autoBackupName(LocalDateTime.now())
            tree.findFile(name)?.delete()
            val doc = tree.createFile("application/octet-stream", name) ?: throw IOException("Could not create the backup file")
            val pw = password(s.encryptBackup)
            try {
                val manifest = context.contentResolver.openOutputStream(doc.uri, "w")?.use { out ->
                    manager.export(out, pw, s.includeFiles)
                } ?: throw IOException("Could not open the backup file")
                // Read the new file back so a bad write is caught now, not on restore day.
                context.contentResolver.openInputStream(doc.uri)?.use { manager.inspect(it, pw) }
                    ?: throw IOException("Could not read the backup back")
                prune(tree, s.keepBackups)
                settings.markBackupDone(System.currentTimeMillis())
                manifest
            } catch (e: Exception) {
                doc.delete()
                settings.markBackupFailed(e.message ?: e.javaClass.simpleName)
                throw e
            } finally {
                pw?.fill(' ')
            }
        }
    }

    /**
     * Saves the diary and notes as one web page where the user chose, for reading in a browser.
     * It has no password and can't be restored from; the .notary backup is for that.
     */
    suspend fun exportPage(uri: Uri, store: VaraStore, filesDir: File, appVersion: String): HtmlExport.Result = lock.withLock {
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { HtmlExport(store, filesDir, appVersion).write(it) }
                ?: throw IOException("Could not open the file")
        }
    }

    /** Saves one backup file where the user chose (Export everything). */
    suspend fun exportTo(uri: Uri, password: CharArray?, includeFiles: Boolean = true): BackupManifest = lock.withLock {
        withContext(Dispatchers.IO) {
            val m = context.contentResolver.openOutputStream(uri, "w")?.use { manager.export(it, password, includeFiles) }
                ?: throw IOException("Could not open the file")
            context.contentResolver.openInputStream(uri)?.use { manager.inspect(it, password) }
            settings.markBackupDone(System.currentTimeMillis())
            m
        }
    }

    suspend fun inspect(uri: Uri, password: CharArray?): BackupManifest = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { manager.inspect(it, password) } ?: throw IOException("Could not open the file")
    }

    /** Replaces all data with the backup. The current data is saved first in the app's own folder. */
    suspend fun restore(uri: Uri, password: CharArray?): RestoreResult = lock.withLock {
        withContext(Dispatchers.IO) {
            val safety = File(context.filesDir, "safety/before-restore.vara")
            context.contentResolver.openInputStream(uri)?.use { manager.restore(it, password, safety) }
                ?: throw IOException("Could not open the file")
        }
    }

    private fun prune(tree: DocumentFile, keep: Int) {
        val files = tree.listFiles().filter { it.isFile && it.name != null }
        val drop = BackupNames.toPrune(files.map { it.name!! }, keep).toSet()
        files.filter { it.name in drop }.forEach { it.delete() }
    }
}
