package app.vara.core

import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.model.TrashType
import app.vara.core.store.SearchFilter
import app.vara.core.store.VaraStore
import app.vara.core.time.DayRange
import app.vara.core.time.Periods
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class StoreTest {
    private var time = 1_000_000L
    private lateinit var driver: JdbcSqlDriver
    private lateinit var store: VaraStore
    private val today = LocalDate.parse("2026-12-29")

    @Before fun setUp() {
        driver = JdbcSqlDriver(null)
        store = VaraStore(driver) { time++ }
    }

    @After fun tearDown() = driver.close()

    @Test fun entriesAreSavedEditedAndOrdered() {
        val a = store.addEntry(today, "Morning yoga #health")
        val b = store.addEntry(today, "Applied to 3 jobs", starred = true)
        store.addEntry(today.minusDays(1), "Yesterday")
        assertEquals(listOf(a, b), store.entriesForDay(today).map { it.id })

        store.updateEntry(a, "Morning yoga, 25 minutes #health", starred = false, attachments = emptyList())
        val e = store.entry(a)!!
        assertEquals("Morning yoga, 25 minutes #health", e.text)
        assertTrue(e.edited)

        // Starring is not an edit.
        store.setEntryStarred(b, false)
        assertFalse(store.entry(b)!!.edited)
        assertFalse(store.entry(b)!!.starred)
    }

    @Test fun deletedEntriesHideAndRestore() {
        val id = store.addEntry(today, "Oops")
        store.deleteEntry(id)
        assertTrue(store.entriesForDay(today).isEmpty())
        assertEquals(TrashType.ENTRY, store.trash().single().type)
        store.restoreEntry(id)
        assertEquals(1, store.entriesForDay(today).size)
        assertTrue(store.trash().isEmpty())
    }

    @Test fun dayMarksAndStats() {
        store.addEntry(today, "a")
        store.addEntry(today, "b", starred = true, attachments = listOf(Attachment(kind = AttachmentKind.IMAGE, file = "x.jpg", name = "x")))
        store.addEntry(today.minusDays(1), "c")
        val range = Periods.week(today)
        val marks = store.dayMarks(range)
        assertEquals(2, marks[today]!!.count)
        assertTrue(marks[today]!!.starred)
        assertFalse(marks[today.minusDays(1)]!!.starred)
        val stats = store.rangeStats(range)
        assertEquals(3, stats.entries)
        assertEquals(2, stats.daysWritten)
        assertEquals(1, stats.starred)
        assertEquals(1, stats.photos)
        assertEquals(1, store.starredInRange(range).size)
    }

    @Test fun onThisDayLooksBack() {
        store.addEntry(today.minusWeeks(1), "week")
        store.addEntry(today.minusMonths(1), "month")
        store.addEntry(today.minusYears(1), "year")
        store.addEntry(today.minusDays(3), "not shown")
        val r = store.onThisDay(today)
        assertEquals(listOf("week", "month", "year"), r.map { it.second.text })
        assertEquals(Periods.Lookback.YEAR, r[2].first)
    }

    @Test fun checklistToggles() {
        val id = store.addEntry(today, "[ ] one\n[ ] two")
        store.toggleEntryCheck(id, 1)
        assertEquals("[ ] one\n[x] two", store.entry(id)!!.text)
    }

    @Test fun summariesSaveAndClear() {
        val key = Periods.weekKey(today)
        store.setSummary(key, "  Good week  ")
        assertEquals("Good week", store.summary(key))
        store.setSummary(Periods.quarterKey(2026, 4), "Quarter")
        assertEquals(2, store.summaries(listOf(key, "q2026-4", "m2026-12")).size)
        store.setSummary(key, " ")
        assertNull(store.summary(key))
    }

    @Test(expected = IllegalArgumentException::class)
    fun badSummaryKeyIsRejected() {
        store.setSummary("nonsense", "x")
    }

    @Test fun channelsTopicsAndGroups() {
        val g = store.addGroup("Health & body")
        val health = store.addChannel("Health", g, Picture(PicKind.ICON, "favorite", 350))
        val ideas = store.addChannel("Ideas", null)
        assertEquals(listOf("General"), store.topics(health).map { it.name })
        val labs = store.addTopic(health, "Lab reports")
        store.addNote(labs, "Vitamin D low")
        val summaries = store.channelSummaries()
        val h = summaries.first { it.channel.id == health }
        assertEquals(2, h.topicCount)
        assertEquals(1, h.noteCount)
        assertEquals("Vitamin D low", h.lastNoteText)
        assertEquals("Lab reports", h.lastNoteTopic)
        assertEquals(g, h.channel.groupId)
        assertEquals("favorite", h.channel.picture.icon)
        assertEquals(0, summaries.first { it.channel.id == ideas }.noteCount)

        // Deleting a group keeps its channels.
        store.deleteGroup(g)
        assertNull(store.channel(health)!!.groupId)
        assertTrue(store.groups().isEmpty())
    }

    @Test fun pinsHaveNoLimitAndReorder() {
        val ids = (1..12).map { store.addChannel("C$it", null) }
        ids.forEach(store::pinChannel)
        fun pinned() = store.channels().filter { it.pinned }.sortedBy { it.pinnedPos }.map { it.id }
        assertEquals(ids, pinned())
        store.movePinned(ids[5], -5)
        assertEquals(ids[5], pinned().first())
        store.movePinned(ids[5], 100)
        assertEquals(ids[5], pinned().last())
        store.unpinChannel(ids[0])
        assertEquals(11, pinned().size)
        assertEquals((1..11).toList(), store.channels().mapNotNull { it.pinnedPos }.sorted())
        // Pinning twice keeps one place.
        store.pinChannel(ids[1])
        assertEquals(11, pinned().size)
    }

    @Test fun notesKeepAttachmentIdsAndExtractedTextOnEdit() {
        val c = store.addChannel("Health", null)
        val t = store.topics(c).first().id
        val pdf = Attachment(kind = AttachmentKind.FILE, file = "a/report.pdf", name = "Blood test report.pdf", mime = "application/pdf", size = 240_000)
        val id = store.addNote(t, "Results #health", listOf(pdf))
        val att = store.note(id)!!.attachments.single()
        assertEquals(Attachment.EXTRACT_PENDING, att.extractState)
        assertEquals(listOf(att.id), store.pendingExtraction().map { it.id })
        store.setExtractedText(att.id, "Vitamin D 18 ng/mL, low", Attachment.EXTRACT_DONE)
        assertTrue(store.pendingExtraction().isEmpty())

        val link = Attachment(kind = AttachmentKind.LINK, url = "https://example.com", name = "Example")
        store.updateNote(id, "Results #health #todo", listOf(link, att), pinned = true, remindAt = 5_000_000L)
        val n = store.note(id)!!
        assertEquals(listOf(AttachmentKind.LINK, AttachmentKind.FILE), n.attachments.map { it.kind })
        assertEquals(att.id, n.attachments[1].id)
        assertEquals("Vitamin D 18 ng/mL, low", n.attachments[1].extractedText)
        assertTrue(n.pinned)
        assertTrue(n.edited)
        assertEquals(id, store.pinnedNote(t)!!.id)

        store.updateNote(id, n.text, listOf(link), pinned = false, remindAt = null)
        assertEquals(1, store.note(id)!!.attachments.size)
        assertEquals(setOf<String>(), store.referencedFiles())
    }

    @Test fun tagsCountOnlyLiveItems() {
        val c = store.addChannel("Jobs", null)
        val t = store.topics(c).first().id
        store.addEntry(today, "#followup call back")
        val n = store.addNote(t, "#followup #todo")
        store.addNote(t, "#todo")
        assertEquals(listOf("followup" to 2, "todo" to 2), store.tagCounts().map { it.tag to it.count })
        store.deleteNote(n)
        assertEquals(listOf("todo" to 1, "followup" to 1), store.tagCounts().map { it.tag to it.count }.sortedByDescending { it.first })
        store.deleteChannel(c)
        assertEquals(listOf("followup" to 1), store.tagCounts().map { it.tag to it.count })
    }

    @Test fun searchFindsTextTagsAndInsideFiles() {
        val c = store.addChannel("Java jobs", null)
        val t = store.addTopic(c, "Interview questions")
        store.addEntry(today, "Blood test results came back", attachments = listOf(
            Attachment(kind = AttachmentKind.FILE, file = "f.pdf", name = "Blood test report.pdf", extractedText = "Vitamin D 18 ng/mL"),
        ))
        store.addNote(t, "HashMap vs ConcurrentHashMap #todo")
        store.addNote(t, "100% sure about this")
        store.setSummary(Periods.monthKey(java.time.YearMonth.of(2026, 12)), "Started vitamin D")

        val r1 = store.search("vitamin")
        assertEquals(1, r1.entries.size)
        assertEquals(1, r1.summaries.size)
        assertTrue(r1.notes.isEmpty())

        assertEquals(1, store.search("concurrent").notes.size) // middle of a word, any case
        assertEquals(1, store.search("#todo").notes.size)
        assertEquals(0, store.search("#tod").notes.size)
        assertEquals(1, store.search("100%").notes.size)
        assertEquals(0, store.search("10_").notes.size)
        assertEquals(2, store.search("interview").notes.size) // topic name matches
        assertEquals(1, store.search("vitamin", SearchFilter.INSIDE_FILES).entries.size)
        assertEquals(0, store.search("blood", SearchFilter.INSIDE_FILES).entries.size)
        assertEquals(1, store.search("", SearchFilter.FILES).entries.size)
        assertTrue(store.search("vitamin", SearchFilter.NOTES).isEmpty)
        assertTrue(store.search("").isEmpty)
    }

    @Test fun remindersSkipDeletedNotes() {
        val c = store.addChannel("Jobs", null)
        val t = store.topics(c).first().id
        val a = store.addNote(t, "Follow up")
        val b = store.addNote(t, "Old")
        store.setReminder(a, 9_000_000L)
        store.setReminder(b, 8_000_000L)
        store.deleteNote(b)
        assertEquals(listOf(a), store.upcomingReminders(time).map { it.noteId })
        assertTrue(store.upcomingReminders(10_000_000L).isEmpty())
        assertEquals("Jobs", store.reminder(a)!!.channelName)
        assertEquals(1, store.search("", SearchFilter.REMINDERS).notes.size)
    }

    @Test fun purgeRemovesOnlyOldDeletes() {
        val c = store.addChannel("Old channel", null)
        val t = store.topics(c).first().id
        store.addNote(t, "inside", listOf(Attachment(kind = AttachmentKind.IMAGE, file = "p.jpg")))
        val keep = store.addEntry(today, "keep")
        val gone = store.addEntry(today, "gone")
        store.deleteEntry(gone)
        store.deleteChannel(c)
        val cutoff = time + 1
        time += 10
        val recent = store.addEntry(today, "recent delete")
        store.deleteEntry(recent)
        store.purgeDeleted(cutoff)
        assertNull(store.entry(gone))
        assertNotNull(store.entry(recent))
        assertNotNull(store.entry(keep))
        assertNull(store.channel(c))
        assertEquals(0, store.counts().attachments)
        assertEquals(1, store.trash().size)
    }

    @Test fun writesBumpChangeCounter() {
        val before = store.changes.value
        store.addEntry(today, "x")
        assertTrue(store.changes.value > before)
    }

    @Test fun topicsByActivityOrdersNewestFirst() {
        val c = store.addChannel("A", null)
        val t1 = store.topics(c).first().id
        val t2 = store.addTopic(c, "Second")
        store.addNote(t1, "old")
        store.addNote(t2, "new")
        assertEquals(t2, store.topicsByActivity().first().topic.id)
    }

    @Test fun rangeQueriesRespectBounds() {
        store.addEntry(LocalDate.parse("2026-09-30"), "q3")
        store.addEntry(LocalDate.parse("2026-10-01"), "q4 start")
        store.addEntry(LocalDate.parse("2026-12-31"), "q4 end")
        assertEquals(listOf("q4 start", "q4 end"), store.entriesInRange(Periods.quarter(2026, 4)).map { it.text })
        assertEquals(1, store.entriesInRange(DayRange(LocalDate.parse("2026-09-30"), LocalDate.parse("2026-09-30"))).size)
    }
}
