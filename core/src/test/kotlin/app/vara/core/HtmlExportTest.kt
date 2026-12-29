package app.vara.core

import app.vara.core.backup.HtmlExport
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.store.VaraStore
import app.vara.core.time.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.Locale

class HtmlExportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.parse("2026-12-29")

    private fun setUp(): Triple<VaraStore, File, File> {
        val root = tmp.newFolder()
        val files = File(root, "attachments").apply { mkdirs() }
        val store = VaraStore(JdbcSqlDriver(File(root, "vara.db")))
        return Triple(store, files, root)
    }

    private fun export(store: VaraStore, files: File): Pair<String, HtmlExport.Result> {
        val out = ByteArrayOutputStream()
        val r = HtmlExport(store, files, "1.0.4", ZoneOffset.UTC, Locale.UK).write(out, now = 1_798_000_000_000)
        return out.toString(Charsets.UTF_8) to r
    }

    @Test fun diarySummariesNotesAndPhotosAreAllInThePage() {
        val (store, files, _) = setUp()
        val photo = ByteArray(5_000) { (it % 251).toByte() }
        File(files, "img").mkdirs(); File(files, "img/run.jpg").writeBytes(photo)
        File(files, "doc.pdf").writeText("pdf")
        store.addEntry(day, "5 km run #running\n[x] Stretch\n[ ] Ice", starred = true, attachments = listOf(
            Attachment(kind = AttachmentKind.IMAGE, file = "img/run.jpg", name = "Run", mime = "image/jpeg"),
            Attachment(kind = AttachmentKind.VOICE, file = "v.m4a", name = "Voice", durationMs = 42_000, extractedText = "felt strong"),
        ))
        store.setSummary(Periods.weekKey(day), "Good week")
        val c = store.addChannel("Health", null)
        val t = store.addTopic(c, "Lab reports")
        store.addNote(t, "Vitamin D low #health", listOf(
            Attachment(kind = AttachmentKind.FILE, file = "doc.pdf", name = "Report.pdf", size = 2_400, extractedText = "Vitamin D 18"),
            Attachment(kind = AttachmentKind.LINK, url = "https://example.com/a?b=1&c=2", name = "Guide"),
        ))

        val (html, r) = export(store, files)
        assertEquals(HtmlExport.Result(entries = 1, notes = 1, summaries = 1, photos = 1), r)
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.endsWith("</html>\n"))
        assertTrue(html.contains("Tuesday 29 December 2026"))
        assertTrue(html.contains("<span class=\"tag\">#running</span>"))
        assertTrue(html.contains("☑ Stretch") && html.contains("☐ Ice"))
        assertTrue(html.contains("★ important"))
        assertTrue(html.contains("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(photo) + "\""))
        assertTrue(html.contains("Voice note, 0:42") && html.contains("felt strong"))
        assertTrue(html.contains("Good week") && html.contains("Week of Monday 28 December 2026"))
        assertTrue(html.contains("Health") && html.contains("Lab reports") && html.contains("Vitamin D low"))
        assertTrue(html.contains("File: Report.pdf, 2 KB") && html.contains("Vitamin D 18"))
        assertTrue(html.contains("href=\"https://example.com/a?b=1&amp;c=2\""))
    }

    @Test fun typedTextCanNeverRunAsCodeInThePage() {
        val (store, files, _) = setUp()
        store.addEntry(day, "<script>alert('x')</script> & \"quotes\" #tag")
        val c = store.addChannel("<img src=x onerror=alert(1)>", null)
        store.addNote(store.topics(c).first().id, "note", listOf(
            Attachment(kind = AttachmentKind.LINK, url = "javascript:alert(1)", name = "bad"),
        ))
        val (html, _) = export(store, files)
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("<img src=x"))
        assertFalse(html.contains("href=\"javascript"))
        assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;quotes&quot;"))
        // The page also forbids scripts outright.
        assertTrue(html.contains("default-src 'none'"))
    }

    @Test fun deletedItemsMissingPhotosAndOutsidePathsAreLeftOut() {
        val (store, files, root) = setUp()
        File(root, "secret.jpg").writeText("outside")
        val gone = store.addEntry(day, "Deleted entry")
        store.deleteEntry(gone)
        store.addEntry(day, "Kept", attachments = listOf(
            Attachment(kind = AttachmentKind.IMAGE, file = "../secret.jpg", name = "Sneaky", mime = "image/jpeg"),
            Attachment(kind = AttachmentKind.IMAGE, file = "missing.jpg", name = "Missing", mime = "image/jpeg"),
            Attachment(kind = AttachmentKind.IMAGE, file = "photo.heic", name = "Phone photo", mime = "image/heic"),
        ))
        val (html, r) = export(store, files)
        assertFalse(html.contains("Deleted entry"))
        assertTrue(html.contains("Kept"))
        assertEquals(0, r.photos)
        assertFalse(html.contains(Base64.getEncoder().encodeToString("outside".toByteArray())))
        assertTrue(html.contains("Photo: Sneaky (not included)"))
    }

    @Test fun manyLargePhotosStreamWithoutHoldingThePageInMemory() {
        val (store, files, _) = setUp()
        val big = ByteArray(3_000_000) { (it % 199).toByte() }
        repeat(20) { i ->
            File(files, "p$i.jpg").writeBytes(big)
            store.addEntry(day.minusDays(i.toLong()), "Photo $i", attachments = listOf(
                Attachment(kind = AttachmentKind.IMAGE, file = "p$i.jpg", name = "P$i", mime = "image/jpeg"),
            ))
        }
        var bytes = 0L
        val counting = object : OutputStream() {
            override fun write(b: Int) { bytes++ }
            override fun write(b: ByteArray, off: Int, len: Int) { bytes += len }
        }
        val r = HtmlExport(store, files, "1.0.4", ZoneOffset.UTC, Locale.UK).write(counting)
        assertEquals(20, r.photos)
        // 60 MB of photos become about 80 MB of page without running out of memory.
        assertTrue("page was $bytes bytes", bytes > 80_000_000)
    }

    @Test fun anEmptyAppStillGivesAValidPage() {
        val (store, files, _) = setUp()
        val (html, r) = export(store, files)
        assertEquals(0, r.entries)
        assertTrue(html.contains("No diary entries."))
        assertTrue(html.trim().endsWith("</html>"))
    }

    /** Writes a sample page with made-up data when PAGE_SAMPLE_OUT is set, for a look in a real browser. */
    @Test fun writesASampleForTheBrowserCheck() {
        val target = System.getenv("PAGE_SAMPLE_OUT") ?: return
        val (store, files, _) = setUp()
        val img = java.awt.image.BufferedImage(640, 360, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val gr = img.createGraphics()
        gr.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(70, 110, 180), 640f, 360f, java.awt.Color(240, 180, 90))
        gr.fillRect(0, 0, 640, 360); gr.dispose()
        javax.imageio.ImageIO.write(img, "jpg", File(files, "walk.jpg"))
        store.addEntry(day, "Morning yoga, 25 minutes. Back felt looser. #health\n[x] Call home\n[ ] Finish module 5", starred = true,
            attachments = listOf(Attachment(kind = AttachmentKind.IMAGE, file = "walk.jpg", name = "Evening walk", mime = "image/jpeg")))
        store.addEntry(day, "Read two chapters before bed. <b>not bold</b> & fine.")
        store.addEntry(day.minusDays(40), "Long day at work, short walk after. #work")
        store.setSummary(Periods.weekKey(day), "Good week for health: yoga 4 mornings.")
        val g = store.addGroup("Health & body")
        val c = store.addChannel("Health", g)
        store.pinChannel(c)
        val t = store.addTopic(c, "Lab reports")
        store.addNote(t, "Vitamin D low, retest in 8 weeks #health", listOf(
            Attachment(kind = AttachmentKind.FILE, file = "r.pdf", name = "Report.pdf", size = 240_000, extractedText = "Vitamin D 18 ng/mL"),
            Attachment(kind = AttachmentKind.VOICE, file = "v.m4a", name = "Voice", durationMs = 65_000, extractedText = "Doctor said to take supplements"),
            Attachment(kind = AttachmentKind.LINK, url = "https://example.com/vitamin-d", name = "Vitamin D guide"),
        ))
        val c2 = store.addChannel("Job search", null)
        store.addNote(store.topics(c2).first().id, "Interview tip: ask about the first 90 days")
        File(target).outputStream().use { HtmlExport(store, files, "1.0.4", ZoneOffset.UTC, Locale.UK).write(it) }
    }
}
