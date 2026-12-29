package app.vara.core.store

import app.vara.core.db.Schema
import app.vara.core.db.SqlDriver
import app.vara.core.db.SqlRow
import app.vara.core.db.queryLong
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.Channel
import app.vara.core.model.ChannelSummary
import app.vara.core.model.Counts
import app.vara.core.model.Entry
import app.vara.core.model.Group
import app.vara.core.model.Note
import app.vara.core.model.NoteLocation
import app.vara.core.model.OwnerType
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.model.Reminder
import app.vara.core.model.TagCount
import app.vara.core.model.Topic
import app.vara.core.model.TopicSummary
import app.vara.core.model.TrashItem
import app.vara.core.model.TrashType
import app.vara.core.text.TextTools
import app.vara.core.time.DayRange
import app.vara.core.time.Periods
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * All reads and writes of Vara's data. Every write runs in a transaction, so a crash
 * mid-way never leaves half a change behind. Calls are blocking: run them off the main thread.
 *
 * Deletes are soft: rows get `deleted_at` and stay restorable for [TRASH_DAYS] days.
 */
class VaraStore(
    private val db: SqlDriver,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _changes = MutableStateFlow(0L)

    /** Bumps after every committed write. Screens re-read when it changes. */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    init {
        Schema.migrate(db)
    }

    private fun <T> write(block: () -> T): T {
        val outer = !db.inTransaction
        val result = db.transaction(block)
        if (outer) _changes.value = _changes.value + 1
        return result
    }

    /** Tells listeners that data changed outside normal writes, for example after a restore. */
    fun notifyChanged() {
        _changes.value = _changes.value + 1
    }

    fun now() = clock()

    // ---------------------------------------------------------------- diary

    fun addEntry(day: LocalDate, text: String, starred: Boolean = false, attachments: List<Attachment> = emptyList()): Long = write {
        val t = now()
        val id = db.insert(
            "INSERT INTO entries (day, created_at, updated_at, text, starred) VALUES (?, ?, ?, ?, ?)",
            listOf(day.toString(), t, t, text, starred.int),
        )
        saveAttachments(OwnerType.ENTRY, id, attachments)
        saveTags(OwnerType.ENTRY, id, text)
        id
    }

    fun updateEntry(id: Long, text: String, starred: Boolean, attachments: List<Attachment>) = write {
        val old = db.query("SELECT text FROM entries WHERE id = ?", listOf(id)) { it.string(0) }.firstOrNull() ?: return@write
        val edited = old != text
        db.update(
            "UPDATE entries SET text = ?, starred = ?, updated_at = ?, edited = edited OR ? WHERE id = ?",
            listOf(text, starred.int, now(), edited.int, id),
        )
        saveAttachments(OwnerType.ENTRY, id, attachments)
        saveTags(OwnerType.ENTRY, id, text)
    }

    fun setEntryStarred(id: Long, starred: Boolean) = write {
        db.update("UPDATE entries SET starred = ? WHERE id = ?", listOf(starred.int, id))
    }

    fun toggleEntryCheck(id: Long, line: Int) = write {
        val text = db.query("SELECT text FROM entries WHERE id = ?", listOf(id)) { it.string(0) }.firstOrNull() ?: return@write
        db.update("UPDATE entries SET text = ?, updated_at = ? WHERE id = ?", listOf(TextTools.toggleCheck(text, line), now(), id))
    }

    fun deleteEntry(id: Long) = write {
        db.update("UPDATE entries SET deleted_at = ? WHERE id = ?", listOf(now(), id))
    }

    fun restoreEntry(id: Long) = write {
        db.update("UPDATE entries SET deleted_at = NULL WHERE id = ?", listOf(id))
    }

    fun entry(id: Long): Entry? =
        withAttachments(db.query("$ENTRY_SELECT WHERE id = ?", listOf(id), ::mapEntry)).firstOrNull()

    fun entriesForDay(day: LocalDate): List<Entry> = entriesInRange(DayRange(day, day))

    fun entriesInRange(range: DayRange): List<Entry> = withAttachments(
        db.query(
            "$ENTRY_SELECT WHERE deleted_at IS NULL AND day BETWEEN ? AND ? ORDER BY day, created_at",
            listOf(range.start.toString(), range.end.toString()),
            ::mapEntry,
        ),
    )

    /** Number of entries and whether any is starred, for each day in [range] that has entries. */
    fun dayMarks(range: DayRange): Map<LocalDate, DayMark> = db.query(
        """SELECT day, COUNT(*), MAX(starred) FROM entries
           WHERE deleted_at IS NULL AND day BETWEEN ? AND ? GROUP BY day""",
        listOf(range.start.toString(), range.end.toString()),
    ) { LocalDate.parse(it.string(0)) to DayMark(it.int(1), it.bool(2)) }.toMap()

    fun starredInRange(range: DayRange): List<Entry> = withAttachments(
        db.query(
            "$ENTRY_SELECT WHERE deleted_at IS NULL AND starred = 1 AND day BETWEEN ? AND ? ORDER BY day, created_at",
            listOf(range.start.toString(), range.end.toString()),
            ::mapEntry,
        ),
    )

    fun rangeStats(range: DayRange): RangeStats {
        val args = listOf(range.start.toString(), range.end.toString())
        return db.query(
            """SELECT COUNT(*), COUNT(DISTINCT day), COALESCE(SUM(starred), 0),
                 (SELECT COUNT(*) FROM attachments a JOIN entries e ON a.owner_type = 'entry' AND a.owner_id = e.id
                  WHERE e.deleted_at IS NULL AND a.kind = 'image' AND e.day BETWEEN ? AND ?)
               FROM entries WHERE deleted_at IS NULL AND day BETWEEN ? AND ?""",
            args + args,
        ) { RangeStats(it.int(0), it.int(1), it.int(2), it.int(3)) }.first()
    }

    /** Entries from one week, one month and one year before [day]. */
    fun onThisDay(day: LocalDate): List<Pair<Periods.Lookback, Entry>> =
        Periods.onThisDay(day).flatMap { (lb, d) -> entriesForDay(d).map { lb to it } }

    fun entryCountOn(day: LocalDate): Int =
        db.queryLong("SELECT COUNT(*) FROM entries WHERE deleted_at IS NULL AND day = ?", listOf(day.toString())).toInt()

    // ---------------------------------------------------------------- summaries

    fun summary(key: String): String? =
        db.query("SELECT text FROM summaries WHERE period_key = ?", listOf(key)) { it.string(0) }.firstOrNull()

    fun summaries(keys: Collection<String>): Map<String, String> {
        if (keys.isEmpty()) return emptyMap()
        return db.query(
            "SELECT period_key, text FROM summaries WHERE period_key IN (${placeholders(keys.size)})",
            keys.toList(),
        ) { it.string(0) to it.string(1) }.toMap()
    }

    /** Every summary, oldest period first, as (period key, text). */
    fun allSummaries(): List<Pair<String, String>> =
        db.query("SELECT period_key, text FROM summaries ORDER BY period_key") { it.string(0) to it.string(1) }

    /** Every diary entry that isn't deleted, oldest first. */
    fun allEntries(): List<Entry> = entriesInRange(DayRange(LocalDate.of(1, 1, 1), LocalDate.of(9999, 12, 31)))

    /** Saves a summary; blank text removes it. */
    fun setSummary(key: String, text: String) = write {
        require(Periods.rangeOfKey(key) != null) { "Bad summary key $key" }
        if (text.isBlank()) {
            db.update("DELETE FROM summaries WHERE period_key = ?", listOf(key))
        } else {
            db.execute(
                "INSERT INTO summaries (period_key, text, updated_at) VALUES (?, ?, ?) " +
                    "ON CONFLICT(period_key) DO UPDATE SET text = excluded.text, updated_at = excluded.updated_at",
                listOf(key, text.trim(), now()),
            )
        }
    }

    // ---------------------------------------------------------------- groups

    fun groups(): List<Group> = db.query(
        "SELECT id, name, position, collapsed FROM channel_groups ORDER BY position, id",
    ) { Group(it.long(0), it.string(1), it.int(2), it.bool(3)) }

    fun addGroup(name: String): Long = write {
        val pos = db.queryLong("SELECT COALESCE(MAX(position), -1) + 1 FROM channel_groups")
        db.insert("INSERT INTO channel_groups (name, position, created_at) VALUES (?, ?, ?)", listOf(name.trim(), pos, now()))
    }

    fun renameGroup(id: Long, name: String) = write {
        db.update("UPDATE channel_groups SET name = ? WHERE id = ?", listOf(name.trim(), id))
    }

    fun setGroupCollapsed(id: Long, collapsed: Boolean) = write {
        db.update("UPDATE channel_groups SET collapsed = ? WHERE id = ?", listOf(collapsed.int, id))
    }

    fun moveGroup(id: Long, delta: Int) = write {
        val ids = groups().map { it.id }.toMutableList()
        reorder(ids, id, delta)
        ids.forEachIndexed { i, gid -> db.update("UPDATE channel_groups SET position = ? WHERE id = ?", listOf(i, gid)) }
    }

    /** Deletes a group. Its channels are kept and become ungrouped. */
    fun deleteGroup(id: Long) = write {
        db.update("UPDATE channels SET group_id = NULL WHERE group_id = ?", listOf(id))
        db.update("DELETE FROM channel_groups WHERE id = ?", listOf(id))
    }

    // ---------------------------------------------------------------- channels

    fun channel(id: Long): Channel? = db.query("$CHANNEL_SELECT WHERE id = ?", listOf(id), ::mapChannel).firstOrNull()

    fun channels(): List<Channel> =
        db.query("$CHANNEL_SELECT WHERE deleted_at IS NULL ORDER BY position, id", mapper = ::mapChannel)

    fun channelSummaries(): List<ChannelSummary> = db.query(
        """SELECT c.id, c.name, c.group_id, c.pic_kind, c.pic_icon, c.pic_hue, c.pic_file, c.pinned_pos, c.position, c.created_at,
             (SELECT COUNT(*) FROM topics t WHERE t.channel_id = c.id AND t.deleted_at IS NULL),
             (SELECT COUNT(*) FROM notes n JOIN topics t ON n.topic_id = t.id
                WHERE t.channel_id = c.id AND n.deleted_at IS NULL AND t.deleted_at IS NULL),
             l.text, l.tname, l.created_at, l.has_att
           FROM channels c
           LEFT JOIN (
             SELECT t.channel_id AS cid, n.text AS text, t.name AS tname, n.created_at AS created_at,
                    EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = 'note' AND a.owner_id = n.id) AS has_att,
                    ROW_NUMBER() OVER (PARTITION BY t.channel_id ORDER BY n.created_at DESC, n.id DESC) AS rn
             FROM notes n JOIN topics t ON n.topic_id = t.id
             WHERE n.deleted_at IS NULL AND t.deleted_at IS NULL
           ) l ON l.cid = c.id AND l.rn = 1
           WHERE c.deleted_at IS NULL
           ORDER BY c.position, c.id""",
    ) {
        ChannelSummary(
            channel = mapChannel(it),
            topicCount = it.int(10),
            noteCount = it.int(11),
            lastNoteText = it.stringOrNull(12)?.let { t -> previewOf(t, it.intOrNull(15) == 1) },
            lastNoteTopic = it.stringOrNull(13),
            lastNoteAt = it.longOrNull(14),
        )
    }

    /** Creates a channel with one topic called General. Returns the channel id. */
    fun addChannel(name: String, groupId: Long?, picture: Picture = Picture(PicKind.LETTER, hue = 180)): Long = write {
        val t = now()
        val pos = db.queryLong("SELECT COALESCE(MAX(position), -1) + 1 FROM channels")
        val id = db.insert(
            "INSERT INTO channels (name, group_id, pic_kind, pic_icon, pic_hue, pic_file, position, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            listOf(name.trim(), groupId, picture.kind.key, picture.icon, picture.hue, picture.file, pos, t),
        )
        addTopic(id, "General", Picture(PicKind.ICON, "tag", picture.hue))
        id
    }

    fun renameChannel(id: Long, name: String) = write {
        db.update("UPDATE channels SET name = ? WHERE id = ?", listOf(name.trim(), id))
    }

    fun setChannelGroup(id: Long, groupId: Long?) = write {
        db.update("UPDATE channels SET group_id = ? WHERE id = ?", listOf(groupId, id))
    }

    fun setChannelPicture(id: Long, picture: Picture) = write {
        db.update(
            "UPDATE channels SET pic_kind = ?, pic_icon = ?, pic_hue = ?, pic_file = ? WHERE id = ?",
            listOf(picture.kind.key, picture.icon, picture.hue, picture.file, id),
        )
    }

    /** Pins a channel to the end of the pinned list. There is no limit on pins. */
    fun pinChannel(id: Long) = write {
        val pos = db.queryLong("SELECT COALESCE(MAX(pinned_pos), 0) + 1 FROM channels WHERE pinned_pos IS NOT NULL AND deleted_at IS NULL")
        db.update("UPDATE channels SET pinned_pos = ? WHERE id = ? AND pinned_pos IS NULL", listOf(pos, id))
    }

    fun unpinChannel(id: Long) = write {
        db.update("UPDATE channels SET pinned_pos = NULL WHERE id = ?", listOf(id))
        renumberPins()
    }

    /** Moves a pinned channel up (delta < 0) or down in the pinned list. */
    fun movePinned(id: Long, delta: Int) = write {
        val ids = pinnedIds().toMutableList()
        if (id !in ids) return@write
        reorder(ids, id, delta)
        ids.forEachIndexed { i, cid -> db.update("UPDATE channels SET pinned_pos = ? WHERE id = ?", listOf(i + 1, cid)) }
    }

    private fun pinnedIds() = db.query(
        "SELECT id FROM channels WHERE pinned_pos IS NOT NULL AND deleted_at IS NULL ORDER BY pinned_pos, id",
    ) { it.long(0) }

    private fun renumberPins() {
        pinnedIds().forEachIndexed { i, cid -> db.update("UPDATE channels SET pinned_pos = ? WHERE id = ?", listOf(i + 1, cid)) }
    }

    fun deleteChannel(id: Long) = write {
        db.update("UPDATE channels SET deleted_at = ?, pinned_pos = NULL WHERE id = ?", listOf(now(), id))
        renumberPins()
    }

    fun restoreChannel(id: Long) = write {
        db.update("UPDATE channels SET deleted_at = NULL WHERE id = ?", listOf(id))
    }

    // ---------------------------------------------------------------- topics

    fun topic(id: Long): Topic? = db.query("$TOPIC_SELECT WHERE id = ?", listOf(id), ::mapTopic).firstOrNull()

    fun topics(channelId: Long): List<Topic> = db.query(
        "$TOPIC_SELECT WHERE channel_id = ? AND deleted_at IS NULL ORDER BY position, id",
        listOf(channelId),
        ::mapTopic,
    )

    fun topicSummaries(channelId: Long): List<TopicSummary> = db.query(
        """SELECT t.id, t.channel_id, t.name, t.pic_kind, t.pic_icon, t.pic_hue, t.pic_file, t.position, t.created_at,
             (SELECT COUNT(*) FROM notes n WHERE n.topic_id = t.id AND n.deleted_at IS NULL),
             l.text, l.created_at, l.has_att
           FROM topics t
           LEFT JOIN (
             SELECT n.topic_id AS tid, n.text AS text, n.created_at AS created_at,
                    EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = 'note' AND a.owner_id = n.id) AS has_att,
                    ROW_NUMBER() OVER (PARTITION BY n.topic_id ORDER BY n.created_at DESC, n.id DESC) AS rn
             FROM notes n WHERE n.deleted_at IS NULL
           ) l ON l.tid = t.id AND l.rn = 1
           WHERE t.channel_id = ? AND t.deleted_at IS NULL
           ORDER BY t.position, t.id""",
        listOf(channelId),
    ) {
        TopicSummary(
            topic = mapTopic(it),
            noteCount = it.int(9),
            lastNoteText = it.stringOrNull(10)?.let { t -> previewOf(t, it.intOrNull(12) == 1) },
            lastNoteAt = it.longOrNull(11),
        )
    }

    fun addTopic(channelId: Long, name: String, picture: Picture = Picture(PicKind.ICON, "tag", 180)): Long = write {
        val pos = db.queryLong("SELECT COALESCE(MAX(position), -1) + 1 FROM topics WHERE channel_id = ?", listOf(channelId))
        db.insert(
            "INSERT INTO topics (channel_id, name, pic_kind, pic_icon, pic_hue, pic_file, position, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            listOf(channelId, name.trim(), picture.kind.key, picture.icon, picture.hue, picture.file, pos, now()),
        )
    }

    fun renameTopic(id: Long, name: String) = write {
        db.update("UPDATE topics SET name = ? WHERE id = ?", listOf(name.trim(), id))
    }

    fun setTopicPicture(id: Long, picture: Picture) = write {
        db.update(
            "UPDATE topics SET pic_kind = ?, pic_icon = ?, pic_hue = ?, pic_file = ? WHERE id = ?",
            listOf(picture.kind.key, picture.icon, picture.hue, picture.file, id),
        )
    }

    fun moveTopic(id: Long, delta: Int) = write {
        val channelId = topic(id)?.channelId ?: return@write
        val ids = topics(channelId).map { it.id }.toMutableList()
        reorder(ids, id, delta)
        ids.forEachIndexed { i, tid -> db.update("UPDATE topics SET position = ? WHERE id = ?", listOf(i, tid)) }
    }

    fun deleteTopic(id: Long) = write {
        db.update("UPDATE topics SET deleted_at = ? WHERE id = ?", listOf(now(), id))
    }

    fun restoreTopic(id: Long) = write {
        db.update("UPDATE topics SET deleted_at = NULL WHERE id = ?", listOf(id))
    }

    fun location(topicId: Long): NoteLocation? {
        val t = topic(topicId) ?: return null
        val c = channel(t.channelId) ?: return null
        return NoteLocation(c, t)
    }

    /** Every live topic with its channel, newest activity first. Used by Share and quick capture. */
    fun topicsByActivity(): List<NoteLocation> {
        val rows = db.query(
            """SELECT t.id FROM topics t JOIN channels c ON t.channel_id = c.id
               WHERE t.deleted_at IS NULL AND c.deleted_at IS NULL
               ORDER BY COALESCE((SELECT MAX(n.created_at) FROM notes n WHERE n.topic_id = t.id AND n.deleted_at IS NULL), t.created_at) DESC""",
        ) { it.long(0) }
        return rows.mapNotNull { location(it) }
    }

    // ---------------------------------------------------------------- notes

    fun note(id: Long): Note? = withNoteAttachments(db.query("$NOTE_SELECT WHERE id = ?", listOf(id), ::mapNote)).firstOrNull()

    fun notes(topicId: Long): List<Note> = withNoteAttachments(
        db.query(
            "$NOTE_SELECT WHERE topic_id = ? AND deleted_at IS NULL ORDER BY created_at, id",
            listOf(topicId),
            ::mapNote,
        ),
    )

    fun addNote(topicId: Long, text: String, attachments: List<Attachment> = emptyList(), at: Long = now()): Long = write {
        val id = db.insert(
            "INSERT INTO notes (topic_id, created_at, updated_at, text) VALUES (?, ?, ?, ?)",
            listOf(topicId, at, at, text),
        )
        saveAttachments(OwnerType.NOTE, id, attachments)
        saveTags(OwnerType.NOTE, id, text)
        id
    }

    fun updateNote(id: Long, text: String, attachments: List<Attachment>, pinned: Boolean, remindAt: Long?) = write {
        val old = db.query("SELECT text FROM notes WHERE id = ?", listOf(id)) { it.string(0) }.firstOrNull() ?: return@write
        val edited = old != text
        db.update(
            "UPDATE notes SET text = ?, pinned = ?, remind_at = ?, updated_at = ?, edited = edited OR ? WHERE id = ?",
            listOf(text, pinned.int, remindAt, now(), edited.int, id),
        )
        saveAttachments(OwnerType.NOTE, id, attachments)
        saveTags(OwnerType.NOTE, id, text)
    }

    fun setNotePinned(id: Long, pinned: Boolean) = write {
        db.update("UPDATE notes SET pinned = ? WHERE id = ?", listOf(pinned.int, id))
    }

    fun setReminder(id: Long, remindAt: Long?) = write {
        db.update("UPDATE notes SET remind_at = ? WHERE id = ?", listOf(remindAt, id))
    }

    fun toggleNoteCheck(id: Long, line: Int) = write {
        val text = db.query("SELECT text FROM notes WHERE id = ?", listOf(id)) { it.string(0) }.firstOrNull() ?: return@write
        db.update("UPDATE notes SET text = ?, updated_at = ? WHERE id = ?", listOf(TextTools.toggleCheck(text, line), now(), id))
    }

    fun moveNote(id: Long, topicId: Long) = write {
        db.update("UPDATE notes SET topic_id = ? WHERE id = ?", listOf(topicId, id))
    }

    fun deleteNote(id: Long) = write {
        db.update("UPDATE notes SET deleted_at = ? WHERE id = ?", listOf(now(), id))
    }

    fun restoreNote(id: Long) = write {
        db.update("UPDATE notes SET deleted_at = NULL WHERE id = ?", listOf(id))
    }

    /** The newest pinned note of a topic, shown in the banner at the top. */
    fun pinnedNote(topicId: Long): Note? = db.query(
        "$NOTE_SELECT WHERE topic_id = ? AND pinned = 1 AND deleted_at IS NULL ORDER BY created_at DESC LIMIT 1",
        listOf(topicId),
        ::mapNote,
    ).firstOrNull()

    /** Reminders that are still to come, soonest first, for live notes only. */
    fun upcomingReminders(after: Long): List<Reminder> = db.query(
        """SELECT n.id, n.remind_at, n.text, c.name, t.name, t.id FROM notes n
           JOIN topics t ON n.topic_id = t.id JOIN channels c ON t.channel_id = c.id
           WHERE n.remind_at IS NOT NULL AND n.remind_at > ? AND n.deleted_at IS NULL
             AND t.deleted_at IS NULL AND c.deleted_at IS NULL
           ORDER BY n.remind_at""",
        listOf(after),
    ) { Reminder(it.long(0), it.long(1), it.string(2), it.string(3), it.string(4), it.long(5)) }

    fun reminder(noteId: Long): Reminder? = db.query(
        """SELECT n.id, n.remind_at, n.text, c.name, t.name, t.id FROM notes n
           JOIN topics t ON n.topic_id = t.id JOIN channels c ON t.channel_id = c.id
           WHERE n.id = ? AND n.remind_at IS NOT NULL AND n.deleted_at IS NULL""",
        listOf(noteId),
    ) { Reminder(it.long(0), it.long(1), it.string(2), it.string(3), it.string(4), it.long(5)) }.firstOrNull()

    // ---------------------------------------------------------------- attachments

    /** Attachments still waiting for text extraction (OCR or PDF text). */
    fun pendingExtraction(limit: Int = 20): List<Attachment> = db.query(
        "$ATTACHMENT_SELECT WHERE extract_state = ${Attachment.EXTRACT_PENDING} AND kind IN ('image', 'file') ORDER BY id LIMIT ?",
        listOf(limit),
    ) { mapAttachment(it) }

    fun setExtractedText(attachmentId: Long, text: String?, state: Int) = write {
        db.update(
            "UPDATE attachments SET extracted_text = ?, extract_state = ? WHERE id = ?",
            listOf(text?.takeIf { it.isNotBlank() }, state, attachmentId),
        )
    }

    /** Every file path the database still refers to, including channel and topic pictures. */
    fun referencedFiles(): Set<String> = (
        db.query("SELECT file FROM attachments WHERE file IS NOT NULL") { it.string(0) } +
            db.query("SELECT pic_file FROM channels WHERE pic_file IS NOT NULL") { it.string(0) } +
            db.query("SELECT pic_file FROM topics WHERE pic_file IS NOT NULL") { it.string(0) }
        ).toSet()

    private fun saveAttachments(owner: OwnerType, ownerId: Long, list: List<Attachment>) {
        val keep = list.filter { it.id != 0L }.map { it.id }.toSet()
        val existing = db.query(
            "SELECT id FROM attachments WHERE owner_type = ? AND owner_id = ?",
            listOf(owner.key, ownerId),
        ) { it.long(0) }
        existing.filter { it !in keep }.forEach { db.update("DELETE FROM attachments WHERE id = ?", listOf(it)) }
        list.forEachIndexed { i, a ->
            if (a.id != 0L && a.id in existing) {
                db.update("UPDATE attachments SET position = ? WHERE id = ?", listOf(i, a.id))
            } else {
                val state = when (a.kind) {
                    AttachmentKind.IMAGE, AttachmentKind.FILE -> if (a.extractedText != null) Attachment.EXTRACT_DONE else a.extractState
                    else -> Attachment.EXTRACT_NONE
                }
                db.insert(
                    """INSERT INTO attachments (owner_type, owner_id, kind, file, name, mime, size, url, duration_ms,
                         extracted_text, extract_state, position, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    listOf(
                        owner.key, ownerId, a.kind.key, a.file, a.name, a.mime, a.size, a.url, a.durationMs,
                        a.extractedText, state, i, now(),
                    ),
                )
            }
        }
    }

    private fun withAttachments(entries: List<Entry>): List<Entry> {
        if (entries.isEmpty()) return entries
        val map = attachmentsFor(OwnerType.ENTRY, entries.map { it.id })
        return entries.map { e -> map[e.id]?.let { e.copy(attachments = it) } ?: e }
    }

    private fun withNoteAttachments(notes: List<Note>): List<Note> {
        if (notes.isEmpty()) return notes
        val map = attachmentsFor(OwnerType.NOTE, notes.map { it.id })
        return notes.map { n -> map[n.id]?.let { n.copy(attachments = it) } ?: n }
    }

    private fun attachmentsFor(owner: OwnerType, ids: List<Long>): Map<Long, List<Attachment>> {
        val out = HashMap<Long, MutableList<Attachment>>()
        ids.chunked(500).forEach { chunk ->
            db.query(
                "SELECT owner_id, ${ATTACHMENT_COLS} FROM attachments WHERE owner_type = ? AND owner_id IN (${placeholders(chunk.size)}) ORDER BY position, id",
                listOf(owner.key) + chunk,
            ) { it.long(0) to mapAttachment(it, 1) }.forEach { (oid, a) -> out.getOrPut(oid) { mutableListOf() }.add(a) }
        }
        return out
    }

    // ---------------------------------------------------------------- tags

    private fun saveTags(owner: OwnerType, ownerId: Long, text: String) {
        db.update("DELETE FROM tags WHERE owner_type = ? AND owner_id = ?", listOf(owner.key, ownerId))
        TextTools.tags(text).forEach {
            db.execute("INSERT OR IGNORE INTO tags (owner_type, owner_id, tag) VALUES (?, ?, ?)", listOf(owner.key, ownerId, it))
        }
    }

    /** Tags used in live entries and notes, most used first. */
    fun tagCounts(): List<TagCount> = db.query(
        """SELECT g.tag, COUNT(*) AS n FROM tags g
           LEFT JOIN entries e ON g.owner_type = 'entry' AND e.id = g.owner_id
           LEFT JOIN notes n ON g.owner_type = 'note' AND n.id = g.owner_id
           LEFT JOIN topics t ON n.topic_id = t.id
           LEFT JOIN channels c ON t.channel_id = c.id
           WHERE (g.owner_type = 'entry' AND e.deleted_at IS NULL AND e.id IS NOT NULL)
              OR (g.owner_type = 'note' AND n.id IS NOT NULL AND n.deleted_at IS NULL AND t.deleted_at IS NULL AND c.deleted_at IS NULL)
           GROUP BY g.tag ORDER BY n DESC, g.tag""",
    ) { TagCount(it.string(0), it.int(1)) }

    /** Rebuilds the tag table from all texts. Used after a restore. */
    fun rebuildTags() = write {
        db.update("DELETE FROM tags")
        db.query("SELECT id, text FROM entries") { it.long(0) to it.string(1) }.forEach { (id, t) -> saveTags(OwnerType.ENTRY, id, t) }
        db.query("SELECT id, text FROM notes") { it.long(0) to it.string(1) }.forEach { (id, t) -> saveTags(OwnerType.NOTE, id, t) }
    }

    // ---------------------------------------------------------------- search

    /**
     * Finds entries, notes and summaries. Text matches anywhere in a word, ignoring case
     * for Latin letters. It also looks in attachment names, links, voice note text, and
     * the text found inside photos and PDFs. A query like `#todo` matches that tag exactly.
     */
    fun search(query: String, filter: SearchFilter = SearchFilter.ALL, limit: Int = 200): SearchResults {
        val q = query.trim()
        if (q.isEmpty() && filter == SearchFilter.ALL) return SearchResults()
        val isTag = q.startsWith("#") && q.length > 1 && !q.contains(' ')
        val tag = if (isTag) q.substring(1).lowercase() else null
        val like = likeArg(q)

        fun attachmentFilter(owner: String, alias: String): String = when (filter) {
            SearchFilter.PHOTOS -> " AND EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id AND a.kind = 'image')"
            SearchFilter.VOICE -> " AND EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id AND a.kind = 'voice')"
            SearchFilter.LINKS -> " AND (EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id AND a.kind = 'link') OR $alias.text LIKE '%http%')"
            SearchFilter.FILES -> " AND EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id AND a.kind = 'file')"
            SearchFilter.INSIDE_FILES -> " AND EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id AND a.extracted_text IS NOT NULL" +
                (if (q.isNotEmpty() && tag == null) " AND a.extracted_text LIKE ? ESCAPE '\\'" else "") + ")"
            else -> ""
        }
        fun attachmentArgs(): List<Any?> = if (filter == SearchFilter.INSIDE_FILES && q.isNotEmpty() && tag == null) listOf(like) else emptyList()

        fun textMatch(owner: String, alias: String, extraLike: List<String> = emptyList()): Pair<String, List<Any?>> = when {
            q.isEmpty() -> "" to emptyList()
            tag != null -> " AND EXISTS(SELECT 1 FROM tags g WHERE g.owner_type = '$owner' AND g.owner_id = $alias.id AND g.tag = ?)" to listOf(tag)
            else -> {
                val extra = extraLike.joinToString("") { " OR $it LIKE ? ESCAPE '\\'" }
                " AND ($alias.text LIKE ? ESCAPE '\\' OR EXISTS(SELECT 1 FROM attachments a WHERE a.owner_type = '$owner' AND a.owner_id = $alias.id " +
                    "AND (a.name LIKE ? ESCAPE '\\' OR a.url LIKE ? ESCAPE '\\' OR a.extracted_text LIKE ? ESCAPE '\\'))$extra)" to
                    List(4 + extraLike.size) { like }
            }
        }

        val wantDiary = filter !in setOf(SearchFilter.NOTES, SearchFilter.REMINDERS)
        val wantNotes = filter != SearchFilter.DIARY

        val entries = if (wantDiary) {
            val (tm, ta) = textMatch("entry", "e")
            val star = if (filter == SearchFilter.IMPORTANT) " AND e.starred = 1" else ""
            withAttachments(
                db.query(
                    "SELECT e.id, e.day, e.created_at, e.updated_at, e.text, e.starred, e.edited FROM entries e WHERE e.deleted_at IS NULL" +
                        star + tm + attachmentFilter("entry", "e") + " ORDER BY e.day DESC, e.created_at DESC LIMIT ?",
                    ta + attachmentArgs() + limit,
                    ::mapEntry,
                ),
            )
        } else emptyList()

        val notes = if (wantNotes) {
            val (tm, ta) = textMatch("note", "n", listOf("t.name", "c.name"))
            val extra = when (filter) {
                SearchFilter.IMPORTANT -> " AND n.pinned = 1"
                SearchFilter.REMINDERS -> " AND n.remind_at IS NOT NULL"
                else -> ""
            }
            val order = if (filter == SearchFilter.REMINDERS) " ORDER BY n.remind_at" else " ORDER BY n.created_at DESC"
            val rows = db.query(
                """SELECT n.id, n.topic_id, n.created_at, n.updated_at, n.text, n.pinned, n.edited, n.remind_at, c.name, t.name
                   FROM notes n JOIN topics t ON n.topic_id = t.id JOIN channels c ON t.channel_id = c.id
                   WHERE n.deleted_at IS NULL AND t.deleted_at IS NULL AND c.deleted_at IS NULL""" +
                    extra + tm + attachmentFilter("note", "n") + order + " LIMIT ?",
                ta + attachmentArgs() + limit,
            ) { NoteHit(mapNote(it), it.string(8), it.string(9)) }
            val withAtt = withNoteAttachments(rows.map { it.note }).associateBy { it.id }
            rows.map { it.copy(note = withAtt[it.note.id] ?: it.note) }
        } else emptyList()

        val sums = if (q.isNotEmpty() && tag == null && filter in setOf(SearchFilter.ALL, SearchFilter.DIARY)) {
            db.query(
                "SELECT period_key, text FROM summaries WHERE text LIKE ? ESCAPE '\\' ORDER BY period_key DESC LIMIT ?",
                listOf(like, limit),
            ) { it.string(0) to it.string(1) }
        } else emptyList()

        return SearchResults(entries, notes, sums)
    }

    // ---------------------------------------------------------------- trash

    fun trash(): List<TrashItem> {
        val items = mutableListOf<TrashItem>()
        items += db.query("SELECT id, day, text, deleted_at FROM entries WHERE deleted_at IS NOT NULL") {
            TrashItem(TrashType.ENTRY, it.long(0), "Diary, ${it.string(1)}: " + previewOf(it.string(2), true), it.long(3))
        }
        items += db.query(
            """SELECT n.id, c.name, t.name, n.text, n.deleted_at FROM notes n JOIN topics t ON n.topic_id = t.id
               JOIN channels c ON t.channel_id = c.id WHERE n.deleted_at IS NOT NULL""",
        ) { TrashItem(TrashType.NOTE, it.long(0), "${it.string(1)} › ${it.string(2)}: " + previewOf(it.string(3), true), it.long(4)) }
        items += db.query(
            "SELECT t.id, c.name, t.name, t.deleted_at FROM topics t JOIN channels c ON t.channel_id = c.id WHERE t.deleted_at IS NOT NULL",
        ) { TrashItem(TrashType.TOPIC, it.long(0), "Topic ${it.string(2)} in ${it.string(1)}", it.long(3)) }
        items += db.query("SELECT id, name, deleted_at FROM channels WHERE deleted_at IS NOT NULL") {
            TrashItem(TrashType.CHANNEL, it.long(0), "Channel ${it.string(1)}", it.long(2))
        }
        return items.sortedByDescending { it.deletedAt }
    }

    fun restore(item: TrashItem) = when (item.type) {
        TrashType.ENTRY -> restoreEntry(item.id)
        TrashType.NOTE -> restoreNote(item.id)
        TrashType.TOPIC -> restoreTopic(item.id)
        TrashType.CHANNEL -> restoreChannel(item.id)
    }

    /** Permanently removes anything deleted before [before]. Files are cleaned up separately. */
    fun purgeDeleted(before: Long) = write {
        val notesOfDeadTopics = """SELECT n.id FROM notes n JOIN topics t ON n.topic_id = t.id JOIN channels c ON t.channel_id = c.id
            WHERE (t.deleted_at IS NOT NULL AND t.deleted_at < ?1) OR (c.deleted_at IS NOT NULL AND c.deleted_at < ?1)
               OR (n.deleted_at IS NOT NULL AND n.deleted_at < ?1)"""
        val deadNotes = db.query(notesOfDeadTopics, listOf(before)) { it.long(0) }
        val deadEntries = db.query("SELECT id FROM entries WHERE deleted_at IS NOT NULL AND deleted_at < ?", listOf(before)) { it.long(0) }
        deadNotes.chunked(500).forEach { c ->
            db.update("DELETE FROM attachments WHERE owner_type = 'note' AND owner_id IN (${placeholders(c.size)})", c)
            db.update("DELETE FROM tags WHERE owner_type = 'note' AND owner_id IN (${placeholders(c.size)})", c)
            db.update("DELETE FROM notes WHERE id IN (${placeholders(c.size)})", c)
        }
        deadEntries.chunked(500).forEach { c ->
            db.update("DELETE FROM attachments WHERE owner_type = 'entry' AND owner_id IN (${placeholders(c.size)})", c)
            db.update("DELETE FROM tags WHERE owner_type = 'entry' AND owner_id IN (${placeholders(c.size)})", c)
            db.update("DELETE FROM entries WHERE id IN (${placeholders(c.size)})", c)
        }
        db.update(
            """DELETE FROM topics WHERE (deleted_at IS NOT NULL AND deleted_at < ?1)
               OR channel_id IN (SELECT id FROM channels WHERE deleted_at IS NOT NULL AND deleted_at < ?1)""",
            listOf(before),
        )
        db.update("DELETE FROM channels WHERE deleted_at IS NOT NULL AND deleted_at < ?", listOf(before))
    }

    // ---------------------------------------------------------------- misc

    fun counts(): Counts = Counts(
        entries = db.queryLong("SELECT COUNT(*) FROM entries WHERE deleted_at IS NULL").toInt(),
        notes = db.queryLong("SELECT COUNT(*) FROM notes WHERE deleted_at IS NULL").toInt(),
        channels = db.queryLong("SELECT COUNT(*) FROM channels WHERE deleted_at IS NULL").toInt(),
        attachments = db.queryLong("SELECT COUNT(*) FROM attachments").toInt(),
    )

    fun isEmpty(): Boolean = counts().let { it.entries == 0 && it.notes == 0 && it.channels == 0 }

    companion object {
        const val TRASH_DAYS = 30

        private const val ENTRY_SELECT = "SELECT id, day, created_at, updated_at, text, starred, edited FROM entries"
        private const val CHANNEL_SELECT = "SELECT id, name, group_id, pic_kind, pic_icon, pic_hue, pic_file, pinned_pos, position, created_at FROM channels"
        private const val TOPIC_SELECT = "SELECT id, channel_id, name, pic_kind, pic_icon, pic_hue, pic_file, position, created_at FROM topics"
        private const val NOTE_SELECT = "SELECT id, topic_id, created_at, updated_at, text, pinned, edited, remind_at FROM notes"
        private const val ATTACHMENT_COLS = "id, kind, file, name, mime, size, url, duration_ms, extracted_text, extract_state"
        private const val ATTACHMENT_SELECT = "SELECT $ATTACHMENT_COLS FROM attachments"

        private val Boolean.int get() = if (this) 1 else 0

        private fun placeholders(n: Int) = List(n) { "?" }.joinToString(",")

        fun likeArg(q: String) = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

        private fun previewOf(text: String, hasAttachment: Boolean): String =
            TextTools.preview(text).ifEmpty { if (hasAttachment) "Attachment" else "" }

        private fun reorder(ids: MutableList<Long>, id: Long, delta: Int) {
            val i = ids.indexOf(id)
            if (i < 0) return
            val j = (i + delta).coerceIn(0, ids.lastIndex)
            if (i == j) return
            ids.removeAt(i)
            ids.add(j, id)
        }

        private fun mapEntry(r: SqlRow) = Entry(
            id = r.long(0), day = LocalDate.parse(r.string(1)), createdAt = r.long(2), updatedAt = r.long(3),
            text = r.string(4), starred = r.bool(5), edited = r.bool(6),
        )

        private fun mapPicture(r: SqlRow, at: Int) = Picture(PicKind.of(r.stringOrNull(at)), r.stringOrNull(at + 1), r.int(at + 2), r.stringOrNull(at + 3))

        private fun mapChannel(r: SqlRow) = Channel(
            id = r.long(0), name = r.string(1), groupId = r.longOrNull(2), picture = mapPicture(r, 3),
            pinnedPos = r.intOrNull(7), position = r.int(8), createdAt = r.long(9),
        )

        private fun mapTopic(r: SqlRow) = Topic(
            id = r.long(0), channelId = r.long(1), name = r.string(2), picture = mapPicture(r, 3),
            position = r.int(7), createdAt = r.long(8),
        )

        private fun mapNote(r: SqlRow) = Note(
            id = r.long(0), topicId = r.long(1), createdAt = r.long(2), updatedAt = r.long(3), text = r.string(4),
            pinned = r.bool(5), edited = r.bool(6), remindAt = r.longOrNull(7),
        )

        private fun mapAttachment(r: SqlRow, at: Int = 0) = Attachment(
            id = r.long(at), kind = AttachmentKind.of(r.string(at + 1)), file = r.stringOrNull(at + 2), name = r.string(at + 3),
            mime = r.stringOrNull(at + 4), size = r.long(at + 5), url = r.stringOrNull(at + 6), durationMs = r.long(at + 7),
            extractedText = r.stringOrNull(at + 8), extractState = r.int(at + 9),
        )
    }
}

data class DayMark(val count: Int, val starred: Boolean)

data class RangeStats(val entries: Int, val daysWritten: Int, val starred: Int, val photos: Int)

enum class SearchFilter(val label: String) {
    ALL("All"), DIARY("Diary"), NOTES("Notes"), IMPORTANT("Important"), REMINDERS("Reminders"),
    INSIDE_FILES("Inside files"), PHOTOS("Photos"), VOICE("Voice"), LINKS("Links"), FILES("Files"),
}

data class NoteHit(val note: Note, val channelName: String, val topicName: String)

data class SearchResults(
    val entries: List<Entry> = emptyList(),
    val notes: List<NoteHit> = emptyList(),
    /** Summary key and text. */
    val summaries: List<Pair<String, String>> = emptyList(),
) {
    val isEmpty get() = entries.isEmpty() && notes.isEmpty() && summaries.isEmpty()
}
