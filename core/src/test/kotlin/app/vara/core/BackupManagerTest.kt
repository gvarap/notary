package app.vara.core

import app.vara.core.backup.BackupCorruptException
import app.vara.core.backup.BackupManager
import app.vara.core.backup.PasswordRequiredException
import app.vara.core.backup.WrongPasswordException
import app.vara.core.db.Schema
import app.vara.core.db.SchemaTooNewException
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.store.VaraStore
import app.vara.core.time.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupManagerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.parse("2026-12-29")

    private inner class Phone(name: String) {
        val root: File = tmp.newFolder(name)
        val files = File(root, "attachments").apply { mkdirs() }
        val driver = JdbcSqlDriver(File(root, "vara.db"))
        val store = VaraStore(driver)
        val backup = BackupManager(store, driver, files, File(root, "cache"), { JdbcSqlDriver(it) }, "1.0.0")
    }

    private fun Phone.fill() {
        File(files, "img").mkdirs()
        File(files, "img/run.jpg").writeBytes(ByteArray(300_000) { (it % 251).toByte() })
        File(files, "doc.pdf").writeText("pdf bytes")
        File(files, "pics").mkdirs()
        File(files, "pics/health.png").writeText("png")
        store.addEntry(day, "5 km run #running", starred = true, attachments = listOf(
            Attachment(kind = AttachmentKind.IMAGE, file = "img/run.jpg", name = "Run", size = 300_000),
        ))
        store.setSummary(Periods.weekKey(day), "Good week")
        val g = store.addGroup("Health")
        val c = store.addChannel("Health", g, Picture(PicKind.PHOTO, null, 350, "pics/health.png"))
        store.pinChannel(c)
        val t = store.addTopic(c, "Lab reports")
        val n = store.addNote(t, "Vitamin D low #health", listOf(
            Attachment(kind = AttachmentKind.FILE, file = "doc.pdf", name = "Report.pdf", extractedText = "Vitamin D 18"),
        ))
        store.setReminder(n, 99_999_999_999L)
    }

    private fun snapshotOf(s: VaraStore) = listOf(
        s.entriesForDay(day).map { Triple(it.text, it.starred, it.attachments.map { a -> a.file }) },
        s.summary(Periods.weekKey(day)),
        s.channelSummaries().map { Triple(it.channel.name, it.channel.pinnedPos, it.channel.picture) },
        s.groups().map { it.name },
        s.search("vitamin").notes.map { it.note.text to it.note.remindAt },
        s.tagCounts(),
        s.counts(),
    )

    @Test fun roundTripToAFreshPhone() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it) }.toByteArray()
        val b = Phone("b")
        val result = b.backup.restore(ByteArrayInputStream(bytes))
        assertEquals(0, result.missingFiles)
        assertEquals(snapshotOf(a.store), snapshotOf(b.store))
        assertTrue(File(b.files, "img/run.jpg").readBytes().contentEquals(File(a.files, "img/run.jpg").readBytes()))
        assertEquals("png", File(b.files, "pics/health.png").readText())
        assertEquals(1, b.store.entriesForDay(day).size)
        // New rows after a restore get fresh ids, not clashing ones.
        val id = b.store.addEntry(day, "after restore")
        assertTrue(b.store.entriesForDay(day).map { it.id }.toSet().size == 2 && id > 0)
    }

    @Test fun encryptedRoundTrip() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it, "pw123".toCharArray()) }.toByteArray()
        val b = Phone("b")
        try { b.backup.restore(ByteArrayInputStream(bytes)); fail() } catch (_: PasswordRequiredException) {}
        try { b.backup.restore(ByteArrayInputStream(bytes), "nope".toCharArray()); fail() } catch (_: WrongPasswordException) {}
        assertTrue(b.store.isEmpty())
        b.backup.restore(ByteArrayInputStream(bytes), "pw123".toCharArray())
        assertEquals(snapshotOf(a.store), snapshotOf(b.store))
        assertEquals(1, b.backup.inspect(ByteArrayInputStream(bytes), "pw123".toCharArray()).notes)
    }

    @Test fun restoreReplacesExistingDataAndKeepsASafetyCopy() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it) }.toByteArray()
        val b = Phone("b")
        b.store.addEntry(day, "only on b")
        File(b.files, "stray.txt").writeText("x")
        val safety = File(b.root, "safety.vara")
        b.backup.restore(ByteArrayInputStream(bytes), safetyBackup = safety)
        assertEquals(listOf("5 km run #running"), b.store.entriesForDay(day).map { it.text })
        assertTrue(safety.length() > 0)

        val c = Phone("c")
        c.backup.restore(safety.inputStream())
        assertEquals(listOf("only on b"), c.store.entriesForDay(day).map { it.text })
    }

    @Test fun damagedBackupChangesNothing() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it) }.toByteArray()
        // Rewrite the zip with one byte of the photo changed.
        val out = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            ZipOutputStream(out).use { zout ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    var data = zin.readBytes()
                    if (e.name == "files/img/run.jpg") data = data.copyOf().also { it[10] = (it[10] + 1).toByte() }
                    zout.putNextEntry(ZipEntry(e.name)); zout.write(data); zout.closeEntry()
                }
            }
        }
        val b = Phone("b")
        b.store.addEntry(day, "precious")
        File(b.files, "keep.jpg").writeText("keep")
        try {
            b.backup.restore(ByteArrayInputStream(out.toByteArray()))
            fail()
        } catch (_: BackupCorruptException) {
        }
        assertEquals(listOf("precious"), b.store.entriesForDay(day).map { it.text })
        assertEquals("keep", File(b.files, "keep.jpg").readText())
    }

    @Test fun unsafePathsAndNonBackupsAreRefused() {
        val evil = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { z -> z.putNextEntry(ZipEntry("../../escape.txt")); z.write(1); z.closeEntry() }
        }.toByteArray()
        val b = Phone("b")
        try { b.backup.restore(ByteArrayInputStream(evil)); fail() } catch (_: BackupCorruptException) {}
        try { b.backup.restore(ByteArrayInputStream("hello".toByteArray())); fail() } catch (_: BackupCorruptException) {}
    }

    @Test fun backupFromNewerAppIsRefused() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it) }.toByteArray()
        val out = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            ZipOutputStream(out).use { zout ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    var data = zin.readBytes()
                    if (e.name == "manifest.json") {
                        data = data.decodeToString().replace("\"schemaVersion\": ${Schema.VERSION}", "\"schemaVersion\": ${Schema.VERSION + 1}").toByteArray()
                    }
                    zout.putNextEntry(ZipEntry(e.name)); zout.write(data); zout.closeEntry()
                }
            }
        }
        try { Phone("b").backup.restore(ByteArrayInputStream(out.toByteArray())); fail() } catch (_: SchemaTooNewException) {}
    }

    @Test fun exportWithoutFilesKeepsDataOnly() {
        val a = Phone("a").apply { fill() }
        val bytes = ByteArrayOutputStream().also { a.backup.export(it, includeFiles = false) }.toByteArray()
        val b = Phone("b")
        val r = b.backup.restore(ByteArrayInputStream(bytes))
        assertEquals(3, r.missingFiles)
        assertEquals(snapshotOf(a.store), snapshotOf(b.store))
    }

    @Test fun backupMadeUnderTheOldNameStillRestores() {
        val a = Phone("a").apply { fill() }
        // The 1.0.0 app was called Vara and named its files like this.
        val old = File(a.root, "Vara backup 2026-12-29 0700.vara")
        old.outputStream().use { a.backup.export(it, "pw123".toCharArray()) }
        val b = Phone("b")
        val newer = BackupManager(b.store, b.driver, b.files, File(b.root, "cache2"), { JdbcSqlDriver(it) }, "1.0.1")
        assertEquals("1.0.0", newer.inspect(old.inputStream(), "pw123".toCharArray()).appVersion)
        newer.restore(old.inputStream(), "pw123".toCharArray())
        assertEquals(snapshotOf(a.store), snapshotOf(b.store))
    }
}
