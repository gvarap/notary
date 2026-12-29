package app.vara.core.model

import java.time.LocalDate

enum class OwnerType(val key: String) {
    ENTRY("entry"), NOTE("note");

    companion object {
        fun of(key: String) = entries.first { it.key == key }
    }
}

enum class AttachmentKind(val key: String) {
    IMAGE("image"), FILE("file"), LINK("link"), VOICE("voice");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: FILE
    }
}

/** How a channel or topic picture is drawn. */
enum class PicKind(val key: String) {
    LETTER("letter"), ICON("icon"), PHOTO("photo");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: LETTER
    }
}

data class Picture(
    val kind: PicKind = PicKind.LETTER,
    val icon: String? = null,
    val hue: Int = 180,
    /** Path relative to the attachments folder, for [PicKind.PHOTO]. */
    val file: String? = null,
)

data class Attachment(
    val id: Long = 0,
    val kind: AttachmentKind,
    /** Path relative to the attachments folder, or null for links. */
    val file: String? = null,
    val name: String = "",
    val mime: String? = null,
    val size: Long = 0,
    val url: String? = null,
    val durationMs: Long = 0,
    /** Text found in a photo or PDF, or a voice note's transcript. Searchable. */
    val extractedText: String? = null,
    val extractState: Int = EXTRACT_PENDING,
) {
    companion object {
        const val EXTRACT_PENDING = 0
        const val EXTRACT_DONE = 1
        const val EXTRACT_NONE = 2
    }
}

data class Entry(
    val id: Long = 0,
    val day: LocalDate,
    val createdAt: Long,
    val updatedAt: Long,
    val text: String,
    val starred: Boolean = false,
    val edited: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
)

data class Group(
    val id: Long,
    val name: String,
    val position: Int,
    val collapsed: Boolean,
)

data class Channel(
    val id: Long,
    val name: String,
    val groupId: Long?,
    val picture: Picture,
    /** Position among pinned channels, or null when not pinned. */
    val pinnedPos: Int?,
    val position: Int,
    val createdAt: Long,
) {
    val pinned get() = pinnedPos != null
}

data class Topic(
    val id: Long,
    val channelId: Long,
    val name: String,
    val picture: Picture,
    val position: Int,
    val createdAt: Long,
)

data class Note(
    val id: Long = 0,
    val topicId: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val text: String,
    val pinned: Boolean = false,
    val edited: Boolean = false,
    val remindAt: Long? = null,
    val attachments: List<Attachment> = emptyList(),
)

/** A channel row for the Notes list: the channel, its counts and its newest note. */
data class ChannelSummary(
    val channel: Channel,
    val topicCount: Int,
    val noteCount: Int,
    val lastNoteText: String?,
    val lastNoteTopic: String?,
    val lastNoteAt: Long?,
)

data class TopicSummary(
    val topic: Topic,
    val noteCount: Int,
    val lastNoteText: String?,
    val lastNoteAt: Long?,
)

data class NoteLocation(val channel: Channel, val topic: Topic)

data class TagCount(val tag: String, val count: Int)

data class Reminder(val noteId: Long, val remindAt: Long, val text: String, val channelName: String, val topicName: String, val topicId: Long)

data class TrashItem(val type: TrashType, val id: Long, val title: String, val deletedAt: Long)

enum class TrashType { ENTRY, NOTE, CHANNEL, TOPIC }

data class Counts(val entries: Int, val notes: Int, val channels: Int, val attachments: Int)
