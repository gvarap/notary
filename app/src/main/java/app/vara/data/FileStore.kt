package app.vara.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import app.vara.core.backup.BackupManager
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** Stores attachment files inside the app, so they're safe even if the original is deleted. */
class FileStore(private val context: Context) {
    val root: File = File(context.filesDir, "attachments").apply { mkdirs() }

    fun file(rel: String): File? = BackupManager.safeChild(root, rel)

    private fun newRel(folder: String, ext: String): String {
        val d = LocalDate.now()
        val clean = ext.lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
        return "$folder/${d.year}/${"%02d".format(d.monthValue)}/${UUID.randomUUID()}.$clean"
    }

    /** Copies a picked or shared file into the app. Returns null if it can't be read. */
    fun import(uri: Uri, forceKind: AttachmentKind? = null): Attachment? {
        val cr = context.contentResolver
        var name = "File"
        var size = -1L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        val mime = cr.getType(uri) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', ""))
        val ext = name.substringAfterLast('.', "").ifEmpty { mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "bin" }
        val kind = forceKind ?: when {
            mime?.startsWith("image/") == true -> AttachmentKind.IMAGE
            mime?.startsWith("audio/") == true -> AttachmentKind.VOICE
            else -> AttachmentKind.FILE
        }
        val rel = newRel(if (kind == AttachmentKind.IMAGE) "images" else "files", ext)
        val target = file(rel) ?: return null
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".part")
        val copied = runCatching {
            cr.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return null
            tmp.renameTo(target)
        }.getOrDefault(false)
        if (!copied) {
            tmp.delete()
            return null
        }
        return Attachment(
            kind = kind,
            file = rel,
            name = name,
            mime = mime,
            size = if (size >= 0) size else target.length(),
            extractState = if (kind == AttachmentKind.IMAGE || kind == AttachmentKind.FILE) Attachment.EXTRACT_PENDING else Attachment.EXTRACT_NONE,
        )
    }

    fun newVoiceFile(): Pair<String, File> {
        val rel = newRel("voice", "m4a")
        val f = file(rel)!!
        f.parentFile?.mkdirs()
        return rel to f
    }

    /** Saves a channel or topic picture, shrunk to at most 512 px. */
    fun importPicture(uri: Uri): String? = runCatching {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val s = info.size
            val scale = minOf(1f, 512f / maxOf(s.width, s.height))
            dec.setTargetSize((s.width * scale).toInt().coerceAtLeast(1), (s.height * scale).toInt().coerceAtLeast(1))
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val rel = newRel("pics", "jpg")
        val f = file(rel)!!
        f.parentFile?.mkdirs()
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rel
    }.getOrNull()

    fun decodeSampled(rel: String, maxSide: Int): Bitmap? {
        val f = file(rel) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Deletes files that nothing refers to any more and that are older than [minAgeMs]. */
    fun deleteOrphans(referenced: Set<String>, minAgeMs: Long = 24L * 60 * 60 * 1000): Int {
        val now = System.currentTimeMillis()
        var n = 0
        val rootPath = root.canonicalPath + File.separator
        root.walkBottomUp().forEach { f ->
            if (f.isFile) {
                val rel = f.canonicalPath.removePrefix(rootPath).replace(File.separatorChar, '/')
                if (rel !in referenced && now - f.lastModified() > minAgeMs && f.delete()) n++
            } else if (f != root && f.list()?.isEmpty() == true) {
                f.delete()
            }
        }
        return n
    }
}
