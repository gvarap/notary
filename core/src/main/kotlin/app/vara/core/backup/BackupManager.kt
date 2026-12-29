package app.vara.core.backup

import app.vara.core.db.DbCopy
import app.vara.core.db.Schema
import app.vara.core.db.SchemaTooNewException
import app.vara.core.db.SqlDriver
import app.vara.core.store.VaraStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupManifest(
    val format: String = FORMAT,
    val formatVersion: Int = FORMAT_VERSION,
    val schemaVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val includesFiles: Boolean,
    val entries: Int,
    val notes: Int,
    val channels: Int,
    val attachments: Int,
    val files: List<BackupFile>,
) {
    companion object {
        const val FORMAT = "vara-backup"
        const val FORMAT_VERSION = 1
    }
}

@Serializable
data class BackupFile(val path: String, val size: Long, val sha256: String)

data class RestoreResult(val manifest: BackupManifest, val missingFiles: Int)

class PasswordRequiredException : IOException("This backup is protected with a password")
class BackupCorruptException(message: String) : IOException(message)

/**
 * Writes and reads Notary backup files (made under the app's first name, Vara, too).
 *
 * A backup is a ZIP with `database.sqlite` (a consistent copy of all data), `files/...`
 * (photos, PDFs, voice notes, channel pictures) and `manifest.json` (versions, counts and a
 * SHA-256 for every file). With a password, the whole ZIP is encrypted with [BackupCrypto].
 *
 * Restoring checks every checksum and the database's integrity before touching current
 * data, upgrades an older backup's schema, then swaps data and files in.
 */
class BackupManager(
    private val store: VaraStore,
    private val db: SqlDriver,
    /** Folder that holds attachment files; paths in the database are relative to it. */
    private val filesDir: File,
    /** Scratch space, for example the app's cache folder. */
    private val workDir: File,
    /** Opens a separate SQLite database file. */
    private val openDriver: (File) -> SqlDriver,
    private val appVersion: String,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun export(output: OutputStream, password: CharArray? = null, includeFiles: Boolean = true): BackupManifest {
        workDir.mkdirs()
        val snap = File(workDir, "snapshot-${System.nanoTime()}.sqlite")
        try {
            snapshotTo(snap)
            val counts = store.counts()
            val sink = if (password != null && password.isNotEmpty()) BackupCrypto.encrypt(output, password) else output
            val files = mutableListOf<BackupFile>()
            ZipOutputStream(NonClosing(sink).takeIf { sink === output } ?: sink).use { zip ->
                files += putFile(zip, DB_ENTRY, snap)
                if (includeFiles) {
                    for (rel in store.referencedFiles().sorted()) {
                        val f = safeChild(filesDir, rel) ?: continue
                        if (f.isFile) files += putFile(zip, FILES_PREFIX + rel, f)
                    }
                }
                val manifest = BackupManifest(
                    schemaVersion = Schema.VERSION,
                    appVersion = appVersion,
                    createdAt = store.now(),
                    includesFiles = includeFiles,
                    entries = counts.entries,
                    notes = counts.notes,
                    channels = counts.channels,
                    attachments = counts.attachments,
                    files = files,
                )
                zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zip.write(json.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
                zip.closeEntry()
                zip.finish()
                return manifest
            }
        } finally {
            snap.delete()
            File(snap.path + "-journal").delete()
        }
    }

    /** Copies the live database into [target] in one read transaction, so the copy is consistent. */
    fun snapshotTo(target: File) {
        target.delete()
        openDriver(target).use { out ->
            Schema.migrate(out)
            out.transaction {
                db.transaction { DbCopy.copyAll(db, out) }
            }
        }
    }

    /**
     * Replaces all current data with the backup in [input]. Nothing changes unless the whole
     * backup checks out. If [safetyBackup] is given and there is data now, it is saved there first.
     */
    fun restore(input: InputStream, password: CharArray? = null, safetyBackup: File? = null): RestoreResult {
        val buffered = BufferedInputStream(input)
        buffered.mark(16)
        val head = ByteArray(BackupCrypto.MAGIC.size)
        val n = buffered.readNBytes(head, 0, head.size)
        buffered.reset()
        val plain: InputStream = if (n == head.size && BackupCrypto.isEncrypted(head)) {
            if (password == null || password.isEmpty()) throw PasswordRequiredException()
            BackupCrypto.decrypt(buffered, password)
        } else buffered

        workDir.mkdirs()
        val dir = File(workDir, "restore-${System.nanoTime()}").apply { mkdirs() }
        try {
            val sums = unzip(plain, dir)
            val manifestFile = File(dir, MANIFEST_ENTRY)
            if (!manifestFile.isFile) throw BackupCorruptException("This file is not a Notary backup")
            val manifest = try {
                json.decodeFromString(BackupManifest.serializer(), manifestFile.readText())
            } catch (e: Exception) {
                throw BackupCorruptException("The backup's manifest is damaged")
            }
            if (manifest.format != BackupManifest.FORMAT) throw BackupCorruptException("This file is not a Notary backup")
            if (manifest.formatVersion > BackupManifest.FORMAT_VERSION || manifest.schemaVersion > Schema.VERSION) {
                throw SchemaTooNewException(manifest.schemaVersion, Schema.VERSION)
            }
            for (f in manifest.files) {
                val actual = sums[f.path] ?: throw BackupCorruptException("A file is missing from the backup: ${f.path}")
                if (actual.first != f.size || actual.second != f.sha256) {
                    throw BackupCorruptException("A file in the backup is damaged: ${f.path}")
                }
            }
            val snap = File(dir, DB_ENTRY)
            if (manifest.files.none { it.path == DB_ENTRY }) throw BackupCorruptException("The backup has no database")

            // Check and upgrade the backup's database on its own before touching live data.
            openDriver(snap).use { s ->
                if (s.userVersion > Schema.VERSION) throw SchemaTooNewException(s.userVersion, Schema.VERSION)
                if (!DbCopy.integrityOk(s)) throw BackupCorruptException("The database in the backup is damaged")
                Schema.migrate(s)
            }

            if (safetyBackup != null && !store.isEmpty()) {
                safetyBackup.parentFile?.mkdirs()
                safetyBackup.outputStream().use { export(it, null, includeFiles = true) }
            }

            // Swap files first, so a failure in the database step can put them back.
            val staged = File(dir, FILES_PREFIX.trimEnd('/'))
            val old = File(filesDir.parentFile, filesDir.name + ".old-${System.nanoTime()}")
            val swapFiles = manifest.includesFiles
            if (swapFiles) {
                if (!staged.exists()) staged.mkdirs()
                if (filesDir.exists() && !filesDir.renameTo(old)) throw IOException("Could not move current files aside")
                if (!staged.renameTo(filesDir)) {
                    // Different file systems: copy instead. If that fails, put the current files back.
                    try {
                        staged.copyRecursively(filesDir, overwrite = true)
                    } catch (e: Exception) {
                        filesDir.deleteRecursively()
                        if (old.exists()) old.renameTo(filesDir)
                        throw e
                    }
                }
            }
            try {
                openDriver(snap).use { s ->
                    db.transaction {
                        DbCopy.deleteAll(db)
                        s.transaction { DbCopy.copyAll(s, db) }
                    }
                }
            } catch (e: Exception) {
                if (swapFiles && old.exists()) {
                    filesDir.deleteRecursively()
                    old.renameTo(filesDir)
                }
                throw e
            }
            if (old.exists()) old.deleteRecursively()
            store.rebuildTags()
            store.notifyChanged()
            val missing = store.referencedFiles().count { rel -> safeChild(filesDir, rel)?.isFile != true }
            return RestoreResult(manifest, missing)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Reads only the manifest, to show what a backup holds before restoring. */
    fun inspect(input: InputStream, password: CharArray? = null): BackupManifest {
        val buffered = BufferedInputStream(input)
        buffered.mark(16)
        val head = ByteArray(BackupCrypto.MAGIC.size)
        val n = buffered.readNBytes(head, 0, head.size)
        buffered.reset()
        val plain = if (n == head.size && BackupCrypto.isEncrypted(head)) {
            if (password == null || password.isEmpty()) throw PasswordRequiredException()
            BackupCrypto.decrypt(buffered, password)
        } else buffered
        ZipInputStream(plain).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == MANIFEST_ENTRY) {
                    return json.decodeFromString(BackupManifest.serializer(), zip.readBytes().decodeToString())
                }
            }
        }
        throw BackupCorruptException("This file is not a Notary backup")
    }

    private fun putFile(zip: ZipOutputStream, name: String, file: File): BackupFile {
        val md = MessageDigest.getInstance("SHA-256")
        zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
        var size = 0L
        DigestInputStream(file.inputStream(), md).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                zip.write(buf, 0, r)
                size += r
            }
        }
        zip.closeEntry()
        return BackupFile(name, size, md.digest().toHex())
    }

    /** Extracts [input] into [dir]. Returns size and SHA-256 per entry name. */
    private fun unzip(input: InputStream, dir: File): Map<String, Pair<Long, String>> {
        val out = HashMap<String, Pair<Long, String>>()
        val canonicalDir = dir.canonicalFile
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val target = File(dir, e.name).canonicalFile
                if (!target.path.startsWith(canonicalDir.path + File.separator)) {
                    throw BackupCorruptException("The backup contains an unsafe path")
                }
                target.parentFile?.mkdirs()
                val md = MessageDigest.getInstance("SHA-256")
                var size = 0L
                target.outputStream().use { fo ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = zip.read(buf)
                        if (r < 0) break
                        md.update(buf, 0, r)
                        fo.write(buf, 0, r)
                        size += r
                    }
                }
                out[e.name] = size to md.digest().toHex()
            }
        }
        return out
    }

    private class NonClosing(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = out.flush()
    }

    companion object {
        const val DB_ENTRY = "database.sqlite"
        const val FILES_PREFIX = "files/"
        const val MANIFEST_ENTRY = "manifest.json"
        const val EXTENSION = BackupNames.EXTENSION

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

        /** Resolves [rel] under [root], refusing paths that escape it. */
        fun safeChild(root: File, rel: String): File? {
            val f = File(root, rel).canonicalFile
            return if (f.path.startsWith(root.canonicalFile.path + File.separator)) f else null
        }
    }
}
