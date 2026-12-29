package app.vara.extract

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Finds text inside photos and files, on the phone, so search can find it.
 * Photos and PDF pages go through ML Kit's on-device text recognition; plain text files are read.
 */
class TextExtractor(private val context: Context) {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun extract(a: Attachment, file: File): String? {
        val mime = a.mime ?: ""
        val name = a.name.lowercase()
        return when {
            a.kind == AttachmentKind.IMAGE || mime.startsWith("image/") -> ocr(InputImage.fromFilePath(context, Uri.fromFile(file)))
            mime == "application/pdf" || name.endsWith(".pdf") -> pdf(file)
            mime.startsWith("text/") || name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".csv") ->
                file.inputStream().use { String(it.readNBytes(MAX_TEXT), Charsets.UTF_8) }
            else -> null
        }
    }

    private suspend fun pdf(file: File): String? {
        val sb = StringBuilder()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for (i in 0 until minOf(r.pageCount, MAX_PDF_PAGES)) {
                    val bmp = r.openPage(i).use { page ->
                        val scale = 1600f / maxOf(page.width, page.height)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                    try {
                        ocr(InputImage.fromBitmap(bmp, 0))?.let { sb.append(it).append('\n') }
                    } finally {
                        bmp.recycle()
                    }
                    if (sb.length > MAX_TEXT) break
                }
            }
        }
        return sb.toString().trim().ifEmpty { null }
    }

    private suspend fun ocr(image: InputImage): String? = recognizer.process(image).await().text.trim().ifEmpty { null }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }

    companion object {
        const val MAX_PDF_PAGES = 15
        const val MAX_TEXT = 200_000
    }
}
