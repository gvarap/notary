package app.vara.qa

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import app.vara.graph
import app.vara.share.ShareActivity
import app.vara.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.time.LocalDate

/**
 * Walks through what a daily user does, on a real emulator with the on-screen keyboard,
 * taking a screenshot at each step. Every name and note here is made up.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class Walkthrough {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()


    private val store get() = rule.activity.graph.store


    /**
     * One test for the whole walk, so the app stays open between steps the way a person uses it.
     * A failed step is recorded with a screenshot and the walk goes on.
     */
    @Test fun walkThroughTheApp() {
        val failed = mutableListOf<String>()
        val steps = listOf<Pair<String, () -> Unit>>(
            "t01_firstLaunch" to ::t01_firstLaunch,
            "t02_newEntryOpensStill" to ::t02_newEntryOpensStill,
            "t03_editEntryAndChecklist" to ::t03_editEntryAndChecklist,
            "t04_weekMonthQuarterAndSummary" to ::t04_weekMonthQuarterAndSummary,
            "t05_channelTopicAndNotes" to ::t05_channelTopicAndNotes,
            "t06_pinGroupAndRename" to ::t06_pinGroupAndRename,
            "t07_search" to ::t07_search,
            "t08_deleteAndUndo" to ::t08_deleteAndUndo,
            "t09_unsavedWritingSurvivesRestart" to ::t09_unsavedWritingSurvivesRestart,
            "t10_rotationKeepsWriting" to ::t10_rotationKeepsWriting,
            "t11_shareAndQuickNote" to ::t11_shareAndQuickNote,
            "t12_settingsAndTrash" to ::t12_settingsAndTrash,
            "t13_longListsStayFast" to ::t13_longListsStayFast,
        )
        for ((name, step) in steps) {
            Qa.log("step $name")
            try {
                step()
            } catch (e: Throwable) {
                failed += name
                Qa.log("FAILED $name: ${e.toString().take(600)}")
                runCatching { Qa.shot("FAIL-$name") }
                // Get back to the main screen for the next step.
                repeat(4) { if (Qa.imeShown() || !onMainScreen()) Qa.device.pressBack() }
                runCatching { rule.activityRule.scenario.onActivity { } }
            }
        }
        Qa.log("failed steps: $failed")
        assertTrue("Failed steps: $failed", failed.isEmpty())
    }

    private fun onMainScreen() = Qa.device.hasObject(By.text("Diary")) && Qa.device.hasObject(By.text("Search"))

    private fun waitText(text: String, ms: Long = 5_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun clickText(text: String) = rule.onAllNodesWithText(text).onFirst().performClick()

    private fun writing() = rule.onNodeWithTag("writing")

    private fun save() {
        rule.onNodeWithTag("editor-confirm").performClick()
        rule.waitForIdle()
    }

    private fun closeKeyboard() {
        if (Qa.imeShown()) Qa.device.pressBack()
        Qa.waitForIme(false, 2_000)
    }

    private fun t01_firstLaunch() {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("compact") == "true") {
            kotlinx.coroutines.runBlocking { rule.activity.graph.settings.setCompact(true) }
        }
        rule.waitForIdle()
        Qa.shot("01-diary-first-launch")
        waitText("Diary")
    }

    private fun t02_newEntryOpensStill() {
        clickText("New entry")
        rule.waitForIdle()
        val problem = Qa.checkStillWhenKeyboardOpens("new entry", "Save", "What happened today?", "Important")
        Qa.shot("02-new-entry-keyboard")
        writing().performTextInput("Morning yoga, 25 minutes. Back felt looser. #health\n[ ] Call home\n[ ] Kafka module 5")
        Qa.shot("03-new-entry-typed")
        val saveBox = Qa.boundsOfText("Save")
        Qa.log("save bounds with keyboard: $saveBox, screen ${Qa.screen}")
        assertTrue("Save is off screen: $saveBox", saveBox != null && Qa.screen.contains(saveBox))
        assertTrue("Save is squeezed: $saveBox", saveBox!!.width() > saveBox.height())
        save()
        waitText("Morning yoga")
        Qa.shot("04-diary-with-entry")
        assertEquals("", problem)
    }

    private fun t03_editEntryAndChecklist() {
        waitText("Morning yoga")
        rule.onAllNodesWithText("Call home").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Mark as important").performClick()
        rule.waitForIdle()
        Qa.shot("05-ticked-and-starred")
        rule.onNodeWithContentDescription("Edit or delete entry").performClick()
        rule.waitForIdle()
        val problem = Qa.checkStillWhenKeyboardOpens("edit entry", "Save", "Edit entry")
        Qa.shot("06-edit-entry-keyboard")
        writing().performTextInput(" Felt great.")
        save()
        waitText("edited")
        Qa.shot("07-entry-edited")
        assertEquals("", problem)
        val e = store.entriesForDay(LocalDate.now()).single()
        assertTrue(e.starred)
        assertTrue(e.text.contains("[x] Call home"))
    }

    private fun t04_weekMonthQuarterAndSummary() {
        clickText("Week")
        rule.waitForIdle()
        Qa.shot("08-week")
        clickText("Add a weekly summary")
        rule.waitForIdle()
        val problem = Qa.checkStillWhenKeyboardOpens("weekly summary", "Save", "Weekly summary")
        writing().performTextInput("Good week for health: yoga 4 mornings.")
        Qa.shot("09-summary-keyboard")
        save()
        waitText("Good week for health")
        clickText("Month")
        rule.waitForIdle()
        Qa.shot("10-month")
        clickText("Quarter")
        rule.waitForIdle()
        Qa.shot("11-quarter")
        clickText("Day")
        assertEquals("", problem)
    }

    private fun t05_channelTopicAndNotes() {
        clickText("Notes")
        rule.waitForIdle()
        Qa.shot("12-notes-empty")
        clickText("New channel")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Name", substring = true)).performTextInput("Health")
        Qa.shot("13-new-channel-keyboard")
        val problem1 = if (Qa.boundsOfText("Create") == null) "Create button not visible" else ""
        rule.onNodeWithTag("editor-confirm").performClick()
        waitText("Channel picture")
        Qa.shot("14-channel-picture")
        clickText("Done")
        waitText("New topic")
        clickText("New topic")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("Lab reports")
        rule.onNodeWithTag("editor-confirm").performClick()
        waitText("Topic picture")
        clickText("Done")
        waitText("Write a note")
        rule.onNode(hasSetTextAction() and hasText("Write a note", substring = true)).performClick()
        val problem2 = Qa.checkStillWhenKeyboardOpens("topic composer", "Lab reports")
        rule.onNode(hasSetTextAction() and hasText("Write a note", substring = true)).performTextInput("Vitamin D low, retest in 8 weeks #health")
        Qa.shot("15-topic-composer-keyboard")
        val send = Qa.boundsOfDesc("Save note")
        Qa.log("send button with keyboard: $send")
        val ime = Qa.imeBounds()
        Qa.log("keyboard window: $ime")
        assertTrue("Send button hidden by keyboard: send=$send keyboard=$ime", send != null && Qa.screen.contains(send) && (ime == null || send.bottom <= ime.top))
        assertTrue("Send button too small, cut off: $send", send!!.height() >= 100)
        rule.onNodeWithContentDescription("Save note").performClick()
        waitText("Vitamin D low")
        closeKeyboard()
        Qa.shot("16-topic-with-note")
        clickText("Vitamin D low, retest in 8 weeks #health")
        rule.waitForIdle()
        val problem3 = Qa.checkStillWhenKeyboardOpens("edit note", "Save", "Edit note")
        Qa.shot("17-edit-note-keyboard")
        Qa.device.pressBack() // hides the keyboard
        Qa.device.pressBack() // closes the unchanged editor
        rule.waitForIdle()
        Qa.shot("18-back-from-note")
        assertEquals("", problem1 + problem2 + problem3)
    }

    private fun t06_pinGroupAndRename() {
        clickText("Notes")
        waitText("Health")
        rule.onAllNodesWithText("Health").onFirst().performTouchInput { longClick() }
        waitText("Pin to the top")
        Qa.shot("19-channel-menu")
        clickText("Pin to the top")
        waitText("Pinned")
        clickText("New")
        waitText("New group")
        clickText("New group")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("Health & body")
        Qa.shot("20-new-group-keyboard")
        rule.onNodeWithTag("editor-confirm").performClick()
        waitText("Health & body")
        Qa.shot("21-notes-pinned-and-group")
        rule.onAllNodesWithText("Health").onFirst().performTouchInput { longClick() }
        waitText("Rename")
        clickText("Rename")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("Health and fitness")
        Qa.shot("22-rename-keyboard")
        rule.onNodeWithTag("editor-confirm").performClick()
        waitText("Health and fitness")
    }

    private fun t07_search() {
        clickText("Search")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("vitamin")
        waitText("Notes · 1")
        Qa.shot("23-search-vitamin")
        rule.onNode(hasSetTextAction()).performTextReplacement("#health")
        waitText("Diary · 1")
        Qa.shot("24-search-tag")
    }

    private fun t08_deleteAndUndo() {
        waitText("Morning yoga")
        rule.onNodeWithContentDescription("Edit or delete entry").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("More options").performClick()
        clickText("Delete entry")
        waitText("Delete this entry?")
        clickText("Delete")
        waitText("Entry deleted")
        Qa.shot("25-deleted-with-undo")
        clickText("Undo")
        waitText("Morning yoga")
        Qa.shot("26-undo-restored")
    }

    private fun t09_unsavedWritingSurvivesRestart() {
        clickText("New entry")
        rule.waitForIdle()
        writing().performTextInput("Draft that must not be lost")
        Thread.sleep(1_200) // the draft is written to disk shortly after typing
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        waitText("Draft that must not be lost", 8_000)
        Qa.shot("27-draft-restored")
        // Closing asks before throwing it away.
        rule.onNodeWithTag("editor-close").performClick()
        waitText("Discard changes?")
        Qa.shot("28-discard-asks")
        clickText("Discard")
        rule.waitForIdle()
        assertTrue(rule.activity.graph.drafts.load() == null)
    }

    private fun t10_rotationKeepsWriting() {
        clickText("New entry")
        rule.waitForIdle()
        writing().performTextInput("Rotation test")
        Qa.device.setOrientationLeft()
        Thread.sleep(1_500)
        rule.waitForIdle()
        Qa.shot("29-rotated-editor")
        waitText("Rotation test")
        Qa.device.setOrientationNatural()
        Thread.sleep(1_000)
        rule.onNodeWithTag("editor-close").performClick()
        waitText("Discard changes?")
        clickText("Discard")
    }

    private fun t11_shareAndQuickNote() {
        val ctx = Qa.instrumentation.targetContext
        ctx.startActivity(
            Intent(ctx, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Interview tip: ask about the first 90 days")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        Qa.device.wait(Until.hasObject(By.text("Save to Notary")), 6_000)
        val problem = Qa.checkStillWhenKeyboardOpens("share", "Save", "Save to Notary")
        Qa.shot("30-share-keyboard")
        Qa.device.findObject(By.text("Save"))?.click()
        Thread.sleep(1_500)
        ctx.startActivity(Intent(ctx, ShareActivity::class.java).setAction(ShareActivity.ACTION_QUICK_NOTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Qa.device.wait(Until.hasObject(By.text("Quick note")), 6_000)
        Qa.shot("31-quick-note-keyboard")
        Qa.device.pressBack()
        Qa.device.pressBack()
        Thread.sleep(800)
        val found = store.search("first 90 days")
        Qa.log("shared text found: entries=${found.entries.size} notes=${found.notes.size}")
        assertTrue("Shared text was not saved", found.entries.size + found.notes.size == 1)
        assertEquals("", problem)
    }

    private fun t12_settingsAndTrash() {
        rule.onAllNodes(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription, listOf("Backup and settings")))
            .onFirst().performClick()
        waitText("Backup and settings")
        Qa.shot("32-settings")
        Qa.device.swipe(Qa.device.displayWidth / 2, Qa.device.displayHeight * 3 / 4, Qa.device.displayWidth / 2, Qa.device.displayHeight / 4, 20)
        Qa.shot("33-settings-scrolled")
    }

    private fun t13_longListsStayFast() {
        val s = store
        val c = s.addChannel("Long list", null)
        val t = s.topics(c).first().id
        val t0 = System.currentTimeMillis()
        repeat(1500) { i -> s.addNote(t, "Note number $i about Java jobs and Kafka #bulk") }
        repeat(1500) { i -> s.addEntry(LocalDate.now().minusDays((i % 400).toLong()), "Entry $i for the long list test #bulk") }
        val insert = System.currentTimeMillis() - t0
        fun ms(block: () -> Unit): Long { val a = System.nanoTime(); block(); return (System.nanoTime() - a) / 1_000_000 }
        val channels = ms { s.channelSummaries() }
        val notes = ms { s.notes(t) }
        val search = ms { s.search("kafka") }
        val tags = ms { s.tagCounts() }
        Qa.log("long lists: insert 3000 rows ${insert}ms, channel list ${channels}ms, topic with 1500 notes ${notes}ms, search ${search}ms, tags ${tags}ms")
        clickText("Notes")
        waitText("Long list")
        clickText("Long list")
        waitText("General")
        val open = ms { clickText("General"); rule.waitForIdle() }
        Qa.log("open topic with 1500 notes on screen: ${open}ms")
        Qa.shot("34-long-topic")
        assertTrue("Opening a long topic took ${open}ms", open < 3_000)
        assertTrue("Search took ${search}ms", search < 1_000)
    }
}
