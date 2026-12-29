package app.vara.data

import android.content.Context
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Unsaved writing, kept on disk while an editor is open. If Android closes the app in the
 * background, the phone turns, or the app crashes, the editor opens again with the text.
 */
@Serializable
data class Draft(
    /** entry, note or summary. */
    val kind: String,
    /** The entry or note being edited, or null for a new entry. */
    val id: Long? = null,
    val day: String? = null,
    val summaryKey: String? = null,
    val summaryTitle: String? = null,
    val text: String = "",
    val starred: Boolean = false,
    val pinned: Boolean = false,
    val remindAt: Long? = null,
    val createdAt: Long? = null,
    val attachments: List<DraftAttachment> = emptyList(),
    /** The saved values when the editor opened, to tell whether anything changed. */
    val originalText: String = "",
    val savedAt: Long = 0,
) {
    companion object {
        const val ENTRY = "entry"
        const val NOTE = "note"
        const val SUMMARY = "summary"
    }
}

@Serializable
data class DraftAttachment(
    val id: Long = 0, val kind: String, val file: String? = null, val name: String = "", val mime: String? = null,
    val size: Long = 0, val url: String? = null, val durationMs: Long = 0, val extractedText: String? = null, val extractState: Int = 0,
) {
    fun toAttachment() = Attachment(id, AttachmentKind.of(kind), file, name, mime, size, url, durationMs, extractedText, extractState)

    companion object {
        fun of(a: Attachment) = DraftAttachment(a.id, a.kind.key, a.file, a.name, a.mime, a.size, a.url, a.durationMs, a.extractedText, a.extractState)
    }
}

class DraftStore(context: Context) {
    private val file = File(context.filesDir, "draft.json")
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var active = false
    @Volatile private var session = 0L

    /** Call when an editor opens; saves for the returned session are accepted until [clear]. */
    @Synchronized
    fun open(): Long { session += 1; active = true; return session }

    /** The session of the editor open now. */
    val current: Long get() = session

    /** Writes the draft, unless its editor has closed or another editor has opened since. */
    @Synchronized
    fun save(d: Draft, forSession: Long = session) {
        if (!active || forSession != session) return
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(Draft.serializer(), d.copy(savedAt = System.currentTimeMillis())))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized
    fun load(): Draft? = runCatching { if (file.isFile) json.decodeFromString(Draft.serializer(), file.readText()) else null }.getOrNull()

    /** Removes the draft, unless another editor has opened since [forSession]. */
    @Synchronized
    fun clear(forSession: Long = session) {
        if (forSession != session) return
        active = false
        file.delete()
    }

    /** Files that an unsaved draft refers to, so housekeeping doesn't delete them. */
    fun files(): Set<String> = load()?.attachments?.mapNotNull { it.file }?.toSet() ?: emptySet()
}
