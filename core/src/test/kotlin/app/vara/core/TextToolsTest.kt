package app.vara.core

import app.vara.core.text.TextTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextToolsTest {
    @Test fun findsTags() {
        assertEquals(listOf("jobsearch", "followup"), TextTools.tags("Applied today #JobSearch and #followup #jobsearch"))
        assertEquals(listOf("todo"), TextTools.tags("#todo at start"))
        assertEquals(emptyList<String>(), TextTools.tags("email me at a#b or C# rocks"))
        assertEquals(listOf("स्वास्थ्य", "health-2026"), TextTools.tags("#स्वास्थ्य #health-2026"))
        assertEquals(listOf("a"), TextTools.tags("line one\n#a"))
    }

    @Test fun togglesChecklistLines() {
        val t = "Plan\n[ ] Yoga\n[x] Run"
        assertEquals("Plan\n[x] Yoga\n[x] Run", TextTools.toggleCheck(t, 1))
        assertEquals("Plan\n[ ] Yoga\n[ ] Run", TextTools.toggleCheck(t, 2))
        assertEquals(t, TextTools.toggleCheck(t, 0))
        assertEquals(t, TextTools.toggleCheck(t, 9))
        assertEquals(1 to 2, TextTools.checklistProgress(t))
        assertNull(TextTools.checklistProgress("no list"))
    }

    @Test fun parsesLines() {
        val ls = TextTools.lines("a\n[X] done\n[ ]open")
        assertEquals(TextTools.Line.Plain("a"), ls[0])
        assertEquals(TextTools.Line.Check(true, "done"), ls[1])
        assertEquals(TextTools.Line.Check(false, "open"), ls[2])
    }

    @Test fun appendsCheckItems() {
        assertEquals("[ ] ", TextTools.appendCheckItem(""))
        assertEquals("a\n[ ] ", TextTools.appendCheckItem("a"))
        assertEquals("a\n[ ] ", TextTools.appendCheckItem("a\n"))
    }

    @Test fun previewsText() {
        assertEquals("Plan ✓ Yoga ○ Call home", TextTools.preview("Plan\n[x] Yoga\n[ ] Call home"))
        assertEquals("abcd…", TextTools.preview("abcdefgh", 5))
    }

    @Test fun findsUrls() {
        assertEquals(listOf("https://example.com/jobs?id=4"), TextTools.urls("See https://example.com/jobs?id=4, thanks"))
    }
}
