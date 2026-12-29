package app.vara.qa

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import app.vara.VaraApp
import app.vara.share.ShareActivity
import app.vara.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Walks through what a daily user does on a real emulator, the way a person would: taps,
 * typing with the on-screen keyboard, Back, rotation. A screenshot is taken at each step.
 * Every name and note here is made up.
 */
@RunWith(AndroidJUnit4::class)
class Walkthrough {
    private val d get() = Qa.device
    private val ctx get() = Qa.instrumentation.targetContext
    private val graph get() = (ctx.applicationContext as VaraApp).graph
    private val store get() = graph.store

    /** Finds something on screen, scrolling down a little if it is below the fold, as a person would. */
    private fun find(sel: BySelector, ms: Long = 6_000): UiObject2 {
        d.wait(Until.findObject(sel), ms)?.let { return it }
        repeat(2) {
            d.swipe(d.displayWidth / 2, d.displayHeight * 2 / 3, d.displayWidth / 2, d.displayHeight / 3, 20); settle()
            d.wait(Until.findObject(sel), 1_500)?.let { return it }
        }
        repeat(4) {
            d.swipe(d.displayWidth / 2, d.displayHeight / 3, d.displayWidth / 2, d.displayHeight * 2 / 3, 20); settle()
            d.wait(Until.findObject(sel), 1_500)?.let { return it }
        }
        error("Not on screen: $sel")
    }
    private fun tap(text: String) = find(By.text(text)).click().also { settle() }
    private fun tapDesc(desc: String) = find(By.desc(desc)).click().also { settle() }
    private fun seen(text: String, ms: Long = 6_000): Boolean {
        if (d.wait(Until.hasObject(By.textContains(text)), ms) == true) return true
        if (Qa.imeShown()) return false
        d.swipe(d.displayWidth / 2, d.displayHeight * 2 / 3, d.displayWidth / 2, d.displayHeight / 3, 20); settle()
        return d.wait(Until.hasObject(By.textContains(text)), 1_500) == true
    }
    private fun expect(text: String, ms: Long = 6_000) = check(seen(text, ms)) { "Expected to see: $text" }
    private fun settle() { d.waitForIdle(1_500); Thread.sleep(400) }
    private fun field(): UiObject2 = find(By.clazz("android.widget.EditText"))
    private fun type(text: String) { field().text = text; settle() }
    private fun back() { d.pressBack(); settle() }

    private fun launch() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        expect("Diary", 10_000)
        settle()
    }

    /** Back to the diary: closes keyboards, editors (discarding) and screens. */
    private fun home() {
        repeat(6) {
            if (d.hasObject(By.text("Discard"))) tap("Discard")
            if (d.hasObject(By.text("Diary")) && d.hasObject(By.text("Search")) && !Qa.imeShown()) {
                // The bottom tab, not the Diary filter on the search screen.
                d.findObjects(By.text("Diary")).maxByOrNull { it.visibleBounds.top }?.click(); settle(); return
            }
            back()
        }
        launch()
    }

    @Test fun walkThroughTheApp() {
        if (InstrumentationRegistry.getArguments().getString("compact") == "true") runBlocking { graph.settings.setCompact(true) }
        launch()
        val steps = listOf<Pair<String, () -> Unit>>(
            "firstLaunch" to ::firstLaunch,
            "newEntry" to ::newEntry,
            "editEntry" to ::editEntry,
            "summaries" to ::summaries,
            "channelTopicNotes" to ::channelTopicNotes,
            "pinGroupRename" to ::pinGroupRename,
            "search" to ::search,
            "deleteUndo" to ::deleteUndo,
            "closeAsksFirst" to ::closeAsksFirst,
            "rotation" to ::rotation,
            "share" to ::share,
            "settings" to ::settings,
            "longLists" to ::longLists,
        )
        val failed = mutableListOf<String>()
        for ((name, step) in steps) {
            Qa.log("step $name")
            try {
                step()
            } catch (e: Throwable) {
                failed += name
                Qa.log("FAILED $name: ${e.toString().take(500)}")
                runCatching { Qa.shot("FAIL-$name") }
            }
            runCatching { home() }
        }
        Qa.log("failed steps: $failed")
        assertTrue("Failed steps: $failed", failed.isEmpty())
    }

    private fun firstLaunch() { Qa.shot("01-diary") }

    private fun newEntry() {
        tapDesc("New entry")
        expect("What happened today?")
        val problem = Qa.checkStillWhenKeyboardOpens("new entry", "Save", "New entry", "Important")
        Qa.shot("02-new-entry-opens")
        check(Qa.imeShown()) { "The keyboard did not open with the new entry" }
        type("Morning yoga, 25 minutes. Back felt looser. #health\n[ ] Call home\n[ ] Finish module 5")
        Qa.shot("03-new-entry-typed")
        val save = find(By.text("Save")).visibleBounds
        check(save.width() > save.height()) { "Save is squeezed: $save" }
        tap("Save")
        expect("Morning yoga")
        Qa.shot("04-diary-with-entry")
        check(problem.isEmpty()) { problem }
    }

    private fun editEntry() {
        tap("Call home")
        tapDesc("Mark as important")
        Qa.shot("05-ticked-and-starred")
        tapDesc("Edit or delete entry")
        expect("Edit entry")
        val problem = Qa.checkStillWhenKeyboardOpens("edit entry", "Save", "Edit entry")
        Qa.shot("06-edit-entry")
        field().text = field().text + " Felt great."
        tap("Save")
        expect("Felt great")
        Qa.shot("07-entry-edited")
        val e = store.entriesForDay(LocalDate.now()).single()
        check(e.starred && e.text.contains("[x] Call home")) { "Edit not saved: $e" }
        check(problem.isEmpty()) { problem }
    }

    private fun summaries() {
        tap("Week"); Qa.shot("08-week")
        tap("Add a weekly summary")
        expect("Weekly summary")
        val problem = Qa.checkStillWhenKeyboardOpens("weekly summary", "Save", "Weekly summary")
        Qa.shot("09-summary-opens")
        type("Good week for health: yoga 4 mornings.")
        tap("Save")
        expect("Good week for health")
        tap("Month"); Qa.shot("10-month")
        tap("Quarter"); Qa.shot("11-quarter")
        tap("Day")
        check(problem.isEmpty()) { problem }
    }

    private fun channelTopicNotes() {
        tap("Notes"); Qa.shot("12-notes-empty")
        tap("New channel")
        expect("Name")
        Qa.waitForIme(true)
        Qa.shot("13-new-channel")
        type("Health")
        tap("Create")
        expect("Channel picture")
        Qa.shot("14-channel-picture")
        d.findObject(By.text("Done"))?.click() ?: run { d.swipe(d.displayWidth / 2, d.displayHeight * 4 / 5, d.displayWidth / 2, d.displayHeight / 5, 15); tap("Done") }
        settle()
        tap("New topic")
        type("Lab reports")
        tap("Create")
        expect("Topic picture")
        d.findObject(By.text("Done"))?.click() ?: run { d.swipe(d.displayWidth / 2, d.displayHeight * 4 / 5, d.displayWidth / 2, d.displayHeight / 5, 15); tap("Done") }
        settle()
        expect("Write a note")
        Qa.shot("15-topic-keyboard-closed")
        val sendClosed = find(By.desc("Save note")).visibleBounds
        field().click(); Qa.waitForIme(true); settle()
        type("Vitamin D low, retest in 8 weeks #health")
        Qa.shot("16-topic-composer-keyboard")
        val send = find(By.desc("Save note")).visibleBounds
        val ime = Qa.imeBounds()
        Qa.log("send button: keyboard closed $sendClosed, open $send, keyboard $ime")
        check(ime == null || send.bottom <= ime.top) { "Send button under the keyboard: $send vs $ime" }
        tapDesc("Save note")
        expect("Vitamin D low")
        if (Qa.imeShown()) back()
        Qa.shot("17-topic-with-note")
        tap("Vitamin D low, retest in 8 weeks #health")
        expect("Edit note")
        val problem = Qa.checkStillWhenKeyboardOpens("edit note", "Save", "Edit note")
        Qa.shot("18-edit-note")
        back(); if (d.hasObject(By.text("Edit note"))) back()
        Qa.shot("19-back-from-note")
        check(problem.isEmpty()) { problem }
    }

    private fun pinGroupRename() {
        tap("Notes")
        d.wait(Until.findObject(By.text("Health")), 6_000); settle()
        for (attempt in 0 until 3) { if (runCatching { find(By.text("Health")).longClick() }.isSuccess) break; settle() }
        settle()
        expect("Pin to the top"); Qa.shot("20-channel-menu")
        tap("Pin to the top")
        expect("Pinned")
        tapDesc("New channel or group"); tap("New group")
        type("Health & body")
        Qa.shot("21-new-group")
        tap("Create")
        expect("Health & body")
        Qa.shot("22-notes-pinned-and-group")
    }

    private fun search() {
        tap("Search")
        type("vitamin")
        expect("Vitamin D low")
        Qa.shot("23-search")
        type("#health")
        expect("Morning yoga")
        Qa.shot("24-search-tag")
    }

    private fun deleteUndo() {
        expect("Morning yoga")
        tapDesc("Edit or delete entry")
        tapDesc("More options")
        tap("Delete entry")
        expect("Delete this entry?")
        tap("Delete")
        expect("Entry deleted")
        Qa.shot("25-deleted-with-undo")
        tap("Undo")
        expect("Morning yoga")
        Qa.shot("26-undo-restored")
    }

    private fun closeAsksFirst() {
        tapDesc("New entry")
        type("Writing I might keep")
        Thread.sleep(1_000)
        check(graph.drafts.load()?.text == "Writing I might keep") { "Draft not on disk: ${graph.drafts.load()}" }
        back(); if (Qa.imeShown() || !seen("Discard changes?", 1_500)) back()
        expect("Discard changes?")
        Qa.shot("27-discard-asks")
        tap("Cancel")
        expect("Writing I might keep")
        back(); if (!seen("Discard changes?", 1_500)) back()
        tap("Discard")
        Thread.sleep(500)
        check(graph.drafts.load() == null) { "Draft left after discard" }
    }

    private fun rotation() {
        tapDesc("New entry")
        type("Rotation test")
        d.setOrientationLeft(); Thread.sleep(1_500); settle()
        Qa.shot("28-rotated-editor")
        expect("Rotation test")
        d.setOrientationNatural(); Thread.sleep(1_000); settle()
        expect("Rotation test")
    }

    private fun share() {
        ctx.startActivity(
            Intent(ctx, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Interview tip: ask about the first 90 days")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        expect("Save to Notary")
        val problem = Qa.checkStillWhenKeyboardOpens("share", "Save", "Save to Notary")
        Qa.shot("29-share")
        tap("Save")
        Thread.sleep(1_500)
        ctx.startActivity(Intent(ctx, ShareActivity::class.java).setAction(ShareActivity.ACTION_QUICK_NOTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        expect("Quick note")
        Qa.waitForIme(true)
        Qa.shot("30-quick-note")
        back(); if (d.hasObject(By.text("Quick note"))) back()
        val found = store.search("first 90 days")
        check(found.entries.size + found.notes.size == 1) { "Shared text not saved once: $found" }
        check(problem.isEmpty()) { problem }
        launch()
    }

    private fun settings() {
        tapDesc("Backup and settings")
        expect("Backup and settings")
        Qa.shot("31-settings")
        d.swipe(d.displayWidth / 2, d.displayHeight * 3 / 4, d.displayWidth / 2, d.displayHeight / 4, 20); settle()
        Qa.shot("32-settings-scrolled")
        d.swipe(d.displayWidth / 2, d.displayHeight * 3 / 4, d.displayWidth / 2, d.displayHeight / 4, 20); settle()
        Qa.shot("33-settings-end")
    }

    private fun longLists() {
        val c = store.addChannel("Long list", null)
        val t = store.topics(c).first().id
        val t0 = System.currentTimeMillis()
        repeat(1500) { i -> store.addNote(t, "Note number $i about job search and Kafka #bulk") }
        repeat(1500) { i -> store.addEntry(LocalDate.now().minusDays((i % 400).toLong()), "Entry $i for the long list test #bulk") }
        Qa.log("long lists: inserted 3000 rows in ${System.currentTimeMillis() - t0}ms")
        tap("Notes")
        d.wait(Until.findObject(By.text("Long list")), 3_000) ?: d.swipe(d.displayWidth / 2, d.displayHeight * 3 / 4, d.displayWidth / 2, d.displayHeight / 4, 15)
        tap("Long list")
        val a = System.currentTimeMillis()
        tap("General")
        expect("Note number 1499")
        Qa.log("open topic with 1500 notes: ${System.currentTimeMillis() - a}ms")
        Qa.shot("34-long-topic")
        val s = System.currentTimeMillis(); store.search("kafka"); Qa.log("search 3000 rows: ${System.currentTimeMillis() - s}ms")
    }
}
