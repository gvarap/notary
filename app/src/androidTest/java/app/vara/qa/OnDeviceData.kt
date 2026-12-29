package app.vara.qa

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vara.VaraApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Backup and restore on a real device, with the real database and files. Made-up data only. */
@RunWith(AndroidJUnit4::class)
class OnDeviceData {
    private val graph get() = (Qa.instrumentation.targetContext.applicationContext as VaraApp).graph

    @Test fun backupWithPasswordRestoresEverything() = runBlocking {
        val store = graph.store
        val day = LocalDate.now().minusDays(3)
        val entry = store.addEntry(day, "Backup check entry #qa")
        val channel = store.addChannel("Backup check", null)
        val topic = store.topics(channel).first().id
        store.addNote(topic, "Backup check note")
        val file = File(Qa.instrumentation.targetContext.cacheDir, "qa-backup.notary")
        val manifest = graph.backup.exportTo(Uri.fromFile(file), "made-up-pass".toCharArray())
        Qa.log("backup: ${file.length()} bytes, entries=${manifest.entries} notes=${manifest.notes}")

        store.addEntry(day, "Written after the backup")
        store.deleteEntry(entry)
        val inspected = graph.backup.inspect(Uri.fromFile(file), "made-up-pass".toCharArray())
        assertEquals(manifest.entries, inspected.entries)

        val result = graph.backup.restore(Uri.fromFile(file), "made-up-pass".toCharArray())
        Qa.log("restore: $result")
        val texts = store.entriesForDay(day).map { it.text }
        assertTrue("Restored entry missing: $texts", "Backup check entry #qa" in texts)
        assertTrue("Entry written after the backup should be gone: $texts", "Written after the backup" !in texts)
        assertTrue(store.search("Backup check note").notes.size == 1)
        // The store still works after a restore.
        store.addEntry(day, "Written after the restore")
        assertTrue(store.entriesForDay(day).any { it.text == "Written after the restore" })
    }
}
