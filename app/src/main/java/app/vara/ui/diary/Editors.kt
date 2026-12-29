package app.vara.ui.diary

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.vara.core.model.Attachment
import app.vara.core.text.TextTools
import app.vara.ui.LocalApp
import app.vara.ui.common.AttachButtons
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.Fmt
import app.vara.ui.common.PendingAttachments
import app.vara.ui.common.rememberAttachController
import app.vara.ui.theme.LocalExtra
import java.time.LocalDate

data class EntryDraft(
    val id: Long? = null,
    val day: LocalDate,
    val text: String = "",
    val starred: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
    val createdAt: Long? = null,
)

/** Adds a checklist item to the end and puts the cursor after it. */
fun TextFieldValue.withCheckItem(): TextFieldValue {
    val t = TextTools.appendCheckItem(text)
    return TextFieldValue(t, TextRange(t.length))
}

fun TextFieldValue.withDictation(s: String): TextFieldValue {
    val t = if (text.isEmpty() || text.endsWith(" ") || text.endsWith("\n")) text + s else "$text $s"
    return TextFieldValue(t, TextRange(t.length))
}

/**
 * Writes or edits a diary entry. Closing with unsaved changes asks first, so nothing is lost
 * by a stray swipe.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryEditorSheet(initial: EntryDraft, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var text by remember { mutableStateOf(TextFieldValue(initial.text, TextRange(initial.text.length))) }
    var starred by remember { mutableStateOf(initial.starred) }
    var day by remember { mutableStateOf(initial.day) }
    val atts = remember { mutableStateListOf<Attachment>().apply { addAll(initial.attachments) } }
    var askDiscard by remember { mutableStateOf(false) }
    val dirty = text.text != initial.text || starred != initial.starred || day != initial.day || atts.toList() != initial.attachments
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        if (v == androidx.compose.material3.SheetValue.Hidden && dirty) { askDiscard = true; false } else true
    })
    val attach = rememberAttachController(onAdd = { atts += it }, onDictated = { text = text.withDictation(it) })
    val focus = remember { FocusRequester() }

    fun save() {
        val t = text.text.trimEnd()
        if (t.isBlank() && atts.isEmpty()) {
            app.toast("Write something or attach a file first")
            return
        }
        val list = atts.toList()
        val id = initial.id
        app.act {
            if (id == null) addEntry(day, t, starred, list) else updateEntry(id, t, starred, list)
        }
        app.diaryDay = day
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = { if (dirty) askDiscard = true else onDismiss() }, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()),
        ) {
            Text(if (initial.id == null) "New diary entry" else "Edit entry", style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.longDay(day) + (initial.createdAt?.let { " · " + Fmt.time(app.context, it) } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    DatePickerDialog(app.context, { _, y, m, d -> day = LocalDate.of(y, m + 1, d) }, day.year, day.monthValue - 1, day.dayOfMonth)
                        .apply { datePicker.maxDate = System.currentTimeMillis() + 86_400_000L * 366 }.show()
                }) {
                    Icon(Icons.Rounded.CalendarMonth, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Change day")
                }
            }
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text("What happened today?") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).focusRequester(focus),
            )
            PendingAttachments(atts, onRemove = { atts.removeAt(it) })
            Spacer(Modifier.size(8.dp))
            AttachButtons(attach, onChecklist = { text = text.withCheckItem() })
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = starred, onClick = { starred = !starred },
                    label = { Text("Important") },
                    leadingIcon = { Icon(if (starred) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, tint = if (starred) LocalExtra.current.star else MaterialTheme.colorScheme.onSurfaceVariant) },
                )
                if (initial.id != null) {
                    TextButton(onClick = {
                        val id = initial.id
                        app.act { deleteEntry(id) }
                        app.undoable("Entry deleted") { restoreEntry(id) }
                        onDismiss()
                    }) {
                        Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Delete")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (dirty) askDiscard = true else onDismiss() }) { Text("Cancel") }
                Button(onClick = ::save) { Text("Save") }
            }
            Spacer(Modifier.size(16.dp))
        }
    }
    LaunchedEffect(Unit) { if (initial.id == null) runCatching { focus.requestFocus() } }
    if (askDiscard) {
        ConfirmDialog(
            title = "Discard changes?", text = "What you wrote in this entry will be lost.", confirm = "Discard",
            onDismiss = { askDiscard = false }, onConfirm = { askDiscard = false; onDismiss() },
        )
    }
}

/** Edits a weekly, monthly or quarterly summary. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummarySheet(key: String, title: String, initial: String, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    var askDiscard by remember { mutableStateOf(false) }
    val dirty = text.text != initial
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        if (v == androidx.compose.material3.SheetValue.Hidden && dirty) { askDiscard = true; false } else true
    })
    val period = when (key.first()) { 'w' -> "week"; 'm' -> "month"; else -> "quarter" }
    ModalBottomSheet(onDismissRequest = { if (dirty) askDiscard = true else onDismiss() }, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).imePadding().navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(
                "The few things you want to remember from this $period.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            OutlinedTextField(
                text, { text = it }, placeholder = { Text("Main events, wins, lessons") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).focusRequester(focus),
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { if (dirty) askDiscard = true else onDismiss() }) { Text("Cancel") }
                Button(onClick = {
                    val t = text.text
                    app.act { setSummary(key, t) }
                    onDismiss()
                }) { Text("Save") }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    if (askDiscard) {
        ConfirmDialog("Discard changes?", "Your changes to this summary will be lost.", "Discard", { askDiscard = false }) {
            askDiscard = false; onDismiss()
        }
    }
}
