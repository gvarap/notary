package app.vara

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.ui.common.AttachmentChip
import app.vara.ui.common.EditorLayout
import app.vara.ui.common.EditorTopBar
import app.vara.ui.common.FormScreen
import app.vara.ui.common.WrappingChips
import app.vara.ui.theme.VaraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Checks the editor layout on a narrow phone with the largest text size, where Save used to
 * be squeezed until its letters stacked, and attachment chips ran off the screen.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h640dp")
class EditorLayoutTest {
    @get:Rule val rule = createComposeRule()

    private fun narrow(compact: Boolean, content: @Composable () -> Unit) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 2f)) {
                VaraTheme(compact = compact) { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
    }

    private fun SemanticsNodeInteraction.lineCount(): Int {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first().lineCount
    }

    private val screenWidth = 320.dp

    private fun assertSaveFits() {
        rule.onNodeWithText("Save").assertIsDisplayed()
        assertEquals("Save must stay on one line", 1, rule.onNodeWithText("Save").lineCount())
        val b = rule.onNodeWithTag("editor-confirm").getBoundsInRoot()
        assertTrue("Save must be fully on screen, right edge ${b.right}", b.right <= screenWidth)
        assertTrue("Save must keep a sensible width, got ${b.right - b.left}", b.right - b.left >= 56.dp)
    }

    private val editor: @Composable () -> Unit = {
        EditorLayout(
            topBar = {
                EditorTopBar(
                    title = "Edit entry with a very long title that cannot fit",
                    subtitle = "Tuesday, 29 December · 16:36",
                    onClose = {}, onConfirm = {},
                    menu = { _ -> },
                )
            },
            toolbar = { Text("toolbar") },
        ) { Text("Some writing") }
    }

    @Test fun saveKeepsItsWidthOnANarrowScreenWithLargeText() {
        narrow(compact = false, editor)
        assertSaveFits()
        rule.onNodeWithTag("editor-close").assertIsDisplayed()
    }

    @Test fun saveKeepsItsWidthInCompactMode() {
        narrow(compact = true, editor)
        assertSaveFits()
    }

    @Test fun attachmentChipsWrapInsteadOfRunningOffScreen() {
        narrow(compact = false) {
            WrappingChips {
                repeat(6) { i ->
                    AttachmentChip(Attachment(kind = AttachmentKind.FILE, name = "A long file name number $i.pdf", size = 240_000), onRemove = {})
                }
            }
        }
        val chips = rule.onAllNodesWithTag("attachments")
        chips.fetchSemanticsNodes().forEach { node ->
            assertTrue("Chips area must stay within the screen", node.boundsInRoot.right <= with(rule.density) { screenWidth.toPx() } + 0.5f)
        }
        rule.onNodeWithText("A long file name number 5.pdf").assertIsDisplayed()
    }

    @Test fun formButtonFitsOnANarrowScreen() {
        narrow(compact = false) {
            FormScreen("Rename this channel with a long title", "Save", confirmEnabled = true, onDismiss = {}, onConfirm = {}) {
                Text("field")
            }
        }
        assertSaveFits()
    }

    @Test fun diaryModeLabelsFitOnOneLineWithLargestText() {
        narrow(compact = false) {
            androidx.compose.material3.SingleChoiceSegmentedButtonRow(Modifier.fillMaxSize()) {
                listOf("Day", "Week", "Month", "Quarter").forEachIndexed { i, l ->
                    SegmentedButton(
                        selected = i == 0, onClick = {}, icon = {},
                        shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, 4),
                    ) { app.vara.ui.common.FitText(l) }
                }
            }
        }
        for (l in listOf("Day", "Week", "Month", "Quarter")) {
            val results = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(l).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val r = results.first()
            assertEquals("$l must stay on one line", 1, r.lineCount)
            assertTrue("$l must not be cut off", !r.isLineEllipsized(0) && !r.hasVisualOverflow)
        }
    }
}
