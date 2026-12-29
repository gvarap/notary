package app.vara.ui.diary

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.vara.core.model.Attachment
import app.vara.core.text.TextTools
import app.vara.data.Draft
import app.vara.data.DraftAttachment
import app.vara.ui.LocalApp
import app.vara.ui.common.AttachToolbar
import app.vara.ui.common.AttachmentChip
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.EditorLayout
import app.vara.ui.common.EditorTopBar
import app.vara.ui.common.Fmt
import app.vara.ui.common.FullScreenDialog
import app.vara.ui.common.WrappingChips
import app.vara.ui.common.rememberAttachController
import app.vara.ui.theme.LocalExtra
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Adds a checklist item to the end and puts the cursor after it. */
fun TextFieldValue.withCheckItem(): TextFieldValue {
    val t = TextTools.appendCheckItem(text)
    return TextFieldValue(t, TextRange(t.length))
}

fun TextFieldValue.withDictation(s: String): TextFieldValue {
    val t = if (text.isEmpty() || text.endsWith(" ") || text.endsWith("\n")) text + s else "$text $s"
    return TextFieldValue(t, TextRange(t.length))
}

/** The borderless writing area used by every editor. */
@Composable
fun WritingField(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, placeholder: String, focus: FocusRequester, minHeight: Int = 220) {
    TextField(
        value = value, onValueChange = onChange,
        placeholder = { Text(placeholder) },
        textStyle = MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight.dp).focusRequester(focus).testTag("writing"),
    )
}

/**
 * Puts the cursor in the text box and shows the keyboard as soon as the screen is on top.
 * Android ignores a request for the keyboard until the window has focus, so this waits for
 * that and asks again until the keyboard is really showing.
 */
@Composable
fun FocusOnOpen(focus: FocusRequester) {
    val keyboard = LocalSoftwareKeyboardController.current
    val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(Unit) {
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        repeat(12) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
            delay(120)
            val shown = androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
            if (shown) return@LaunchedEffect
        }
    }
}

/** Writes the draft to disk shortly after each change, off the main thread. */
@Composable
fun AutosaveDraft(snapshot: () -> Draft) {
    val app = LocalApp.current
    val session = remember { app.editorSession }
    LaunchedEffect(Unit) {
        snapshotFlow(snapshot).debounce(400).collect { d -> withContext(Dispatchers.IO) { app.graph.drafts.save(d, session) } }
    }
}

/**
 * Writes a new diary entry or edits one, full screen, in one step. Unsaved writing is kept
 * on disk until it is saved or discarded, and closing with changes asks first.
 */
@Composable
fun EntryEditor(initial: Draft, restored: Boolean, onClose: () -> Unit) {
    val app = LocalApp.current
    var text by remember { mutableStateOf(TextFieldValue(initial.text, TextRange(initial.text.length))) }
    var starred by remember { mutableStateOf(initial.starred) }
    var day by remember { mutableStateOf(initial.day?.let(LocalDate::parse) ?: LocalDate.now()) }
    val atts = remember { mutableStateListOf<Attachment>().apply { addAll(initial.attachments.map { it.toAttachment() }) } }
    val startAtts = remember { initial.attachments.map { it.toAttachment() } }
    var askDiscard by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    val dirty = restored || text.text != initial.text || starred != initial.starred || day.toString() != (initial.day ?: day.toString()) || atts.toList() != startAtts
    val focus = remember { FocusRequester() }
    val attach = rememberAttachController(onAdd = { atts += it }, onDictated = { text = text.withDictation(it) })

    fun snapshot() = initial.copy(text = text.text, starred = starred, day = day.toString(), attachments = atts.map(DraftAttachment::of))
    AutosaveDraft(::snapshot)

    fun close() { if (dirty) askDiscard = true else onClose() }
    fun save() {
        val t = text.text.trimEnd()
        if (t.isBlank() && atts.isEmpty()) { app.toast("Write something or attach a file first"); return }
        val list = atts.toList(); val id = initial.id; val d = day; val s = starred
        app.diaryDay = d
        app.saveEditor(snapshot()) { if (id == null) addEntry(d, t, s, list) else updateEntry(id, t, s, list) }
    }

    FullScreenDialog(onDismissRequest = ::close) {
        EditorLayout(
            topBar = {
                EditorTopBar(
                    title = if (initial.id == null) "New entry" else "Edit entry",
                    subtitle = Fmt.longDay(day) + (initial.createdAt?.let { " · " + Fmt.time(app.context, it) } ?: ""),
                    onClose = ::close, onConfirm = ::save,
                    menu = if (initial.id == null) null else { closeMenu ->
                        DropdownMenuItem(text = { Text("Delete entry") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { closeMenu(); askDelete = true })
                    },
                )
            },
            details = {
                FilterChip(
                    selected = starred, onClick = { starred = !starred }, label = { Text("Important") },
                    leadingIcon = {
                        Icon(if (starred) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(18.dp),
                            tint = if (starred) LocalExtra.current.star else MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                )
                FilterChip(
                    selected = false,
                    onClick = {
                        DatePickerDialog(app.context, { _, y, m, dd -> day = LocalDate.of(y, m + 1, dd) }, day.year, day.monthValue - 1, day.dayOfMonth).show()
                    },
                    label = { Text("Change day") },
                    leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp)) },
                )
            },
            attachments = if (atts.isEmpty()) null else {
                { WrappingChips { atts.forEachIndexed { i, a -> AttachmentChip(a, onRemove = { atts.removeAt(i) }) } } }
            },
            toolbar = { AttachToolbar(attach, onChecklist = { text = text.withCheckItem() }) },
        ) {
            WritingField(text, { text = it }, "What happened today?", focus)
        }
        FocusOnOpen(focus)
        if (askDiscard) DiscardDialog({ askDiscard = false }) { askDiscard = false; onClose() }
        if (askDelete) {
            ConfirmDialog("Delete this entry?", "It moves to Recently deleted, where you can restore it for 30 days.", "Delete", { askDelete = false }) {
                val id = initial.id ?: return@ConfirmDialog
                app.act { deleteEntry(id) }
                app.undoable("Entry deleted") { restoreEntry(id) }
                askDelete = false
                onClose()
            }
        }
    }
}

@Composable
fun DiscardDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    ConfirmDialog("Discard changes?", "What you wrote here since the last save will be lost.", "Discard", onKeep, onDiscard)
}

/** Edits a weekly, monthly or quarterly summary, full screen. */
@Composable
fun SummaryEditor(initial: Draft, restored: Boolean, onClose: () -> Unit) {
    val app = LocalApp.current
    var text by remember { mutableStateOf(TextFieldValue(initial.text, TextRange(initial.text.length))) }
    var askDiscard by remember { mutableStateOf(false) }
    val dirty = restored || text.text != initial.originalText
    val focus = remember { FocusRequester() }
    val key = initial.summaryKey ?: return
    val period = when (key.first()) { 'w' -> "week"; 'm' -> "month"; else -> "quarter" }

    AutosaveDraft { initial.copy(text = text.text) }

    fun close() { if (dirty) askDiscard = true else onClose() }

    FullScreenDialog(onDismissRequest = ::close) {
        EditorLayout(
            topBar = {
                EditorTopBar(
                    title = initial.summaryTitle ?: "Summary",
                    subtitle = "The few things to remember from this $period",
                    onClose = ::close,
                    onConfirm = { val t = text.text; app.saveEditor(initial.copy(text = t)) { setSummary(key, t) } },
                )
            },
        ) {
            WritingField(text, { text = it }, "Main events, wins, lessons", focus)
        }
        FocusOnOpen(focus)
        if (askDiscard) DiscardDialog({ askDiscard = false }) { askDiscard = false; onClose() }
    }
}
