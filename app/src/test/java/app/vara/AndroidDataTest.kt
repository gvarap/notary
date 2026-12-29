package app.vara

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vara.core.backup.BackupManager
import app.vara.core.db.Schema
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.store.SearchFilter
import app.vara.core.store.VaraStore
import app.vara.data.AndroidSqlDriver
import app.vara.data.AppSettings
import app.vara.reminders.ReminderScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/** Runs the shared data code on Android's own SQLite, through the app's driver. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36])
class AndroidDataTest {
    private lateinit var context: Context
    private lateinit var root: File
    private lateinit var driver: AndroidSqlDriver
    private lateinit var store: VaraStore
    private val day = LocalDate.parse("2026-12-29")

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        root = File(context.filesDir, "t-${System.nanoTime()}").apply { mkdirs() }
        driver = AndroidSqlDriver.open(File(root, "vara.db"))
        store = VaraStore(driver)
    }

    @After fun tearDown() {
        driver.close()
        root.deleteRecursively()
    }

    @Test fun schemaIsCreatedOnce() {
        assertEquals(Schema.VERSION, driver.userVersion)
        driver.close()
        driver = AndroidSqlDriver.open(File(root, "vara.db"))
        store = VaraStore(driver)
        assertEquals(Schema.VERSION, driver.userVersion)
    }

    @Test fun diaryAndNotesWorkOnAndroidSqlite() {
        val e = store.addEntry(day, "Morning yoga #health", starred = true)
        store.updateEntry(e, "Morning yoga, 25 minutes #health", true, emptyList())
        assertTrue(store.entry(e)!!.edited)
        val g = store.addGroup("Health")
        val c = store.addChannel("Fitness", g, Picture(PicKind.ICON, "fitness_center", 160))
        store.pinChannel(c)
        val t = store.addTopic(c, "Running")
        store.addNote(t, "5 km in 31:40 #running", listOf(Attachment(kind = AttachmentKind.IMAGE, file = "a.jpg", name = "Route")))
        val s = store.channelSummaries().single()
        assertEquals("5 km in 31:40 #running", s.lastNoteText)
        assertEquals("Running", s.lastNoteTopic)
        assertEquals(1, s.channel.pinnedPos)
        assertEquals(2, store.topicSummaries(c).size)
        assertEquals(1, store.search("31:40").notes.size)
        assertEquals(1, store.search("#health").entries.size)
        assertEquals(1, store.search("", SearchFilter.PHOTOS).notes.size)
        assertEquals(listOf("health", "running"), store.tagCounts().map { it.tag }.sorted())
        assertEquals(1, store.dayMarks(app.vara.core.time.Periods.week(day))[day]!!.count)
    }

    @Test fun transactionsRollBackOnFailure() {
        try {
            driver.transaction {
                store.addEntry(day, "half")
                error("boom")
            }
        } catch (_: IllegalStateException) {
        }
        assertTrue(store.entriesForDay(day).isEmpty())
    }

    @Test fun backupRoundTripWithAndroidSqlite() {
        val files = File(root, "attachments").apply { mkdirs() }
        File(files, "a.jpg").writeBytes(ByteArray(5000) { it.toByte() })
        store.addEntry(day, "Photo day", attachments = listOf(Attachment(kind = AttachmentKind.IMAGE, file = "a.jpg", name = "A")))
        val c = store.addChannel("Ideas", null)
        store.addNote(store.topics(c).first().id, "One app for everything #important")
        val mgr = BackupManager(store, driver, files, File(root, "work"), { AndroidSqlDriver.open(it) }, "test")
        val bytes = ByteArrayOutputStream().also { mgr.export(it, "secret1".toCharArray()) }.toByteArray()

        val root2 = File(root, "phone2").apply { mkdirs() }
        val files2 = File(root2, "attachments").apply { mkdirs() }
        AndroidSqlDriver.open(File(root2, "vara.db")).use { d2 ->
            val s2 = VaraStore(d2)
            val m2 = BackupManager(s2, d2, files2, File(root2, "work"), { AndroidSqlDriver.open(it) }, "test")
            val r = m2.restore(ByteArrayInputStream(bytes), "secret1".toCharArray())
            assertEquals(0, r.missingFiles)
            assertEquals(listOf("Photo day"), s2.entriesForDay(day).map { it.text })
            assertEquals(1, s2.search("#important").notes.size)
            assertEquals(5000L, File(files2, "a.jpg").length())
        }
    }

    @Test fun dueRemindersAreShownAndTheNextIsArmed() {
        val c = store.addChannel("Jobs", null)
        val t = store.topics(c).first().id
        val due = store.addNote(t, "Call back")
        val later = store.addNote(t, "Follow up")
        val now = System.currentTimeMillis()
        store.setReminder(due, now - 60_000)
        store.setReminder(later, now + 3_600_000)
        ReminderScheduler(context, store).rescheduleAll()
        assertNull(store.note(due)!!.remindAt)
        assertEquals(now + 3_600_000, store.note(later)!!.remindAt)
        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm
        assertEquals(now + 3_600_000, alarm!!.triggerAtTime)
    }

    @Test fun backupWarningWaitsThreeDays() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        val fresh = AppSettings(lastChangeAt = now - 1000, lastBackupAt = 0, firstRunAt = now - day)
        assertFalse(fresh.backupStale(now))
        val old = AppSettings(lastChangeAt = now - 1000, lastBackupAt = now - 4 * day, firstRunAt = now - 30 * day)
        assertTrue(old.backupStale(now))
        assertFalse(old.copy(healthCheck = false).backupStale(now))
        val upToDate = AppSettings(lastChangeAt = now - 5 * day, lastBackupAt = now - 4 * day, firstRunAt = now - 30 * day)
        assertFalse(upToDate.backupStale(now))
    }

    @Test fun aClosedEditorNeverTouchesTheNextEditorsDraft() {
        val drafts = app.vara.data.DraftStore(context)
        drafts.clear()
        val first = drafts.open()
        drafts.save(app.vara.data.Draft(app.vara.data.Draft.ENTRY, text = "first"), first)
        val second = drafts.open()
        drafts.save(app.vara.data.Draft(app.vara.data.Draft.ENTRY, text = "second"), second)
        // A late save and a late clear from the first editor must not replace or remove the second draft.
        drafts.save(app.vara.data.Draft(app.vara.data.Draft.ENTRY, text = "first, late"), first)
        drafts.clear(first)
        assertEquals("second", drafts.load()?.text)
        drafts.clear(second)
        assertEquals(null, drafts.load())
        // Once closed, nothing more is written for that session.
        drafts.save(app.vara.data.Draft(app.vara.data.Draft.ENTRY, text = "after close"), second)
        assertEquals(null, drafts.load())
    }
}
