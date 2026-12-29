package app.vara.ui.notes

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.TextRange
import app.vara.data.Draft
import app.vara.data.DraftAttachment
import app.vara.ui.common.AttachToolbar
import app.vara.ui.common.AttachmentChip
import app.vara.ui.common.EditorLayout
import app.vara.ui.common.EditorTopBar
import app.vara.ui.common.FullScreenDialog
import app.vara.ui.common.WrappingChips
import app.vara.ui.diary.AutosaveDraft
import app.vara.ui.diary.DiscardDialog
import app.vara.ui.diary.FocusOnOpen
import app.vara.ui.diary.WritingField
import androidx.compose.ui.focus.FocusRequester
import app.vara.core.model.Attachment
import app.vara.core.model.Note
import app.vara.core.text.TextTools
import app.vara.ui.LocalApp
import app.vara.ui.rememberQuery
import app.vara.ui.common.AttachmentsView
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.EmptyState
import app.vara.ui.common.Fmt
import app.vara.ui.common.PendingAttachments
import app.vara.ui.common.RichText
import app.vara.ui.common.TopicPic
import app.vara.ui.common.rememberAttachController
import app.vara.ui.diary.withCheckItem
import app.vara.ui.diary.withDictation
import app.vara.ui.theme.LocalDims
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

private sealed interface FeedRow {
    data class Sep(val day: LocalDate) : FeedRow
    data class Item(val note: Note) : FeedRow
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicScreen(topicId: Long, focusNote: Long?) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val loc = rememberQuery(topicId) { location(topicId) }
    val notes = rememberQuery(topicId) { notes(topicId) }
    var picture by remember { mutableStateOf(false) }
    var text by rememberSaveable(topicId, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val pending = remember { mutableStateListOf<Attachment>() }
    var attachSheet by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val attach = rememberAttachController(onAdd = { pending += it; attachSheet = false }, onDictated = { text = text.withDictation(it); attachSheet = false })

    val rows = remember(notes) {
        val out = mutableListOf<FeedRow>()
        var last: LocalDate? = null
        notes?.forEach { n ->
            val d = Fmt.day(n.createdAt)
            if (d != last) { out += FeedRow.Sep(d); last = d }
            out += FeedRow.Item(n)
        }
        out.asReversed().toList()
    }
    LaunchedEffect(focusNote, rows.size > 0) {
        if (focusNote != null && rows.isNotEmpty()) {
            val i = rows.indexOfFirst { it is FeedRow.Item && it.note.id == focusNote }
            if (i >= 0) list.scrollToItem(i)
        }
    }
    val pinned = notes?.lastOrNull { it.pinned }

    fun send() {
        val t = text.text.trimEnd()
        if (t.isBlank() && pending.isEmpty()) return
        val atts = pending.toList()
        // If the save fails, put the note back in the box so nothing typed is lost.
        app.act(onError = { if (text.text.isEmpty() && pending.isEmpty()) { text = TextFieldValue(t, TextRange(t.length)); pending.addAll(atts) } }) {
            addNote(topicId, t, atts)
        }
        text = TextFieldValue("")
        pending.clear()
        scope.launch { list.animateScrollToItem(0) }
    }

    if (loc == null) return
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            TopicPic(loc.topic.picture, loc.topic.name, 40.dp, onClick = { picture = true })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(loc.topic.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(loc.channel.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (pinned != null) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable {
                    val i = rows.indexOfFirst { it is FeedRow.Item && it.note.id == pinned.id }
                    if (i >= 0) scope.launch { list.animateScrollToItem(i) }
                }.padding(horizontal = 16.dp, vertical = if (dims.compact) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PushPin, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Pinned: " + TextTools.preview(pinned.text).ifEmpty { "Attachment" },
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.weight(1f)) {
            if (notes != null && notes.isEmpty()) {
                EmptyState(Icons.Rounded.StickyNote2, "No notes in this topic yet. Write the first one below.")
            }
            LazyColumn(
                state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = if (dims.compact) 4.dp else 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(if (dims.compact) 3.dp else 5.dp),
            ) {
                items(rows, key = { r -> if (r is FeedRow.Item) "n" + r.note.id else "d" + (r as FeedRow.Sep).day }) { r ->
                    when (r) {
                        is FeedRow.Sep -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(Fmt.relDay(r.day), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp))
                            }
                        }
                        is FeedRow.Item -> NoteBubble(r.note, highlight = r.note.id == focusNote, onOpen = { app.openNote(r.note) })
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(if (dims.compact) 4.dp else 6.dp)) {
                PendingAttachments(pending, onRemove = { pending.removeAt(it) })
                Row(verticalAlignment = Alignment.Bottom) {
                    Box {
                        IconButton(onClick = { attachSheet = true }) { Icon(Icons.Rounded.AttachFile, "Attach photo, file, link, voice or checklist") }
                        DropdownMenu(attachSheet, onDismissRequest = { attachSheet = false }) {
                            listOf(
                                "Photo" to attach.photo, "File" to attach.file, "Link" to attach.link,
                                "Voice note" to attach.voice, "Speak to type" to attach.dictate,
                                "Checklist item" to { text = text.withCheckItem() },
                            ).forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { attachSheet = false; action() }) }
                        }
                    }
                    TextField(
                        value = text, onValueChange = { text = it },
                        placeholder = { Text("Write a note") },
                        modifier = Modifier.weight(1f).heightIn(min = if (dims.compact) 40.dp else 48.dp, max = 180.dp),
                        shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                        textStyle = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.width(4.dp))
                    FilledIconButton(onClick = ::send, modifier = Modifier.size(if (dims.compact) 40.dp else 48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Save note")
                    }
                }
            }
        }
    }

    if (picture) PictureSheet(false, loc.topic.name, loc.topic.picture, onChange = { p -> app.act { setTopicPicture(topicId, p) } }) { picture = false }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteBubble(n: Note, highlight: Boolean, onOpen: () -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    Surface(
        color = if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(dims.bubbleRadius, dims.bubbleRadius, dims.bubbleRadius, 4.dp),
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = onOpen),
    ) {
        Column(Modifier.padding(start = if (dims.compact) 8.dp else 11.dp, end = if (dims.compact) 4.dp else 6.dp, top = if (dims.compact) 4.dp else 7.dp)) {
            if (n.text.isNotBlank()) RichText(n.text, Modifier.padding(end = 4.dp), onToggle = { line -> app.act { toggleNoteCheck(n.id, line) } })
            AttachmentsView(n.attachments)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val remind = n.remindAt
                if (remind != null) {
                    Icon(Icons.Rounded.Notifications, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    Text(" " + Fmt.whenFull(app.context, remind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                if (n.pinned) Icon(Icons.Rounded.PushPin, "Pinned", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Text(
                    (if (n.edited) " edited " else " ") + Fmt.time(app.context, n.createdAt),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = onOpen, modifier = Modifier.size(if (dims.compact) 26.dp else 30.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, "Edit, pin, remind or delete note", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private data class Preset(val label: String, val at: LocalDateTime)

private fun presets(now: LocalDateTime = LocalDateTime.now()): List<Preset> {
    val today = now.toLocalDate()
    val nine = LocalTime.of(9, 0)
    val out = mutableListOf<Preset>()
    if (now.toLocalTime().isBefore(LocalTime.of(17, 0))) out += Preset("Later today, 6 pm", today.atTime(18, 0))
    out += Preset("Tomorrow, 9 am", today.plusDays(1).atTime(nine))
    val fri = today.with(TemporalAdjusters.next(DayOfWeek.FRIDAY))
    if (fri != today.plusDays(1)) out += Preset("Friday, 9 am", fri.atTime(nine))
    out += Preset("Next Monday, 9 am", today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(nine))
    return out
}

private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Edit, pin, remind, move or delete a note, full screen. */
@Composable
fun NoteEditor(initial: Draft, restored: Boolean, onClose: () -> Unit) {
    val app = LocalApp.current
    val noteId = initial.id ?: return
    var text by remember { mutableStateOf(TextFieldValue(initial.text, TextRange(initial.text.length))) }
    var pinned by remember { mutableStateOf(initial.pinned) }
    var remindAt by remember { mutableStateOf(initial.remindAt) }
    val atts = remember { mutableStateListOf<Attachment>().apply { addAll(initial.attachments.map { it.toAttachment() }) } }
    val startAtts = remember { initial.attachments.map { it.toAttachment() } }
    var askDiscard by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var remindMenu by remember { mutableStateOf(false) }
    val dirty = restored || text.text != initial.text || pinned != initial.pinned || remindAt != initial.remindAt || atts.toList() != startAtts
    val focus = remember { FocusRequester() }
    val attach = rememberAttachController(onAdd = { atts += it }, onDictated = { text = text.withDictation(it) })
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) app.toast("Reminders need notifications. You can allow them in Android settings.")
    }

    fun snapshot() = initial.copy(text = text.text, pinned = pinned, remindAt = remindAt, attachments = atts.map(DraftAttachment::of))
    AutosaveDraft(::snapshot)

    fun close() { if (dirty) askDiscard = true else onClose() }
    fun save() {
        val t = text.text.trimEnd()
        if (t.isBlank() && atts.isEmpty()) { app.toast("Write something or attach a file first"); return }
        val list = atts.toList(); val p = pinned; val r = remindAt
        val current = snapshot()
        if (r != null && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (r != null && r != initial.remindAt) app.message("Reminder set for " + Fmt.whenFull(app.context, r))
        app.saveEditor(current) { updateNote(noteId, t, list, p, r) }
    }
    fun pickDateTime() {
        val now = LocalDateTime.now()
        DatePickerDialog(app.context, { _, y, m, d ->
            TimePickerDialog(app.context, { _, h, min ->
                val at = LocalDateTime.of(y, m + 1, d, h, min)
                if (at.isAfter(LocalDateTime.now())) remindAt = at.millis() else app.toast("Pick a time in the future")
            }, 9, 0, DateFormat.is24HourFormat(app.context)).show()
        }, now.year, now.monthValue - 1, now.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
    }

    FullScreenDialog(onDismissRequest = ::close) {
        EditorLayout(
            topBar = {
                EditorTopBar(
                    title = "Edit note",
                    subtitle = initial.createdAt?.let { Fmt.whenFull(app.context, it) },
                    onClose = ::close, onConfirm = ::save,
                    menu = { closeMenu ->
                        DropdownMenuItem(text = { Text("Move to another topic") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                            onClick = { closeMenu(); moving = true })
                        DropdownMenuItem(text = { Text("Delete note") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { closeMenu(); askDelete = true })
                    },
                )
            },
            details = {
                FilterChip(selected = pinned, onClick = { pinned = !pinned }, label = { Text(if (pinned) "Pinned" else "Pin") },
                    leadingIcon = { Icon(Icons.Rounded.PushPin, null, Modifier.size(18.dp)) })
                Box {
                    FilterChip(
                        selected = remindAt != null, onClick = { remindMenu = true },
                        label = { Text(remindAt?.let { "Remind " + Fmt.whenFull(app.context, it) } ?: "Remind me") },
                        leadingIcon = { Icon(Icons.Rounded.Notifications, null, Modifier.size(18.dp)) },
                    )
                    DropdownMenu(remindMenu, onDismissRequest = { remindMenu = false }) {
                        presets().forEach { p -> DropdownMenuItem(text = { Text(p.label) }, onClick = { remindAt = p.at.millis(); remindMenu = false }) }
                        DropdownMenuItem(text = { Text("Pick a date and time") }, onClick = { remindMenu = false; pickDateTime() })
                        if (remindAt != null) DropdownMenuItem(text = { Text("No reminder") }, onClick = { remindAt = null; remindMenu = false })
                    }
                }
            },
            attachments = if (atts.isEmpty()) null else {
                { WrappingChips { atts.forEachIndexed { i, a -> AttachmentChip(a, onRemove = { atts.removeAt(i) }) } } }
            },
            toolbar = { AttachToolbar(attach, onChecklist = { text = text.withCheckItem() }) },
        ) {
            WritingField(text, { text = it }, "Write a note", focus)
        }
        FocusOnOpen(focus)
        if (askDiscard) DiscardDialog({ askDiscard = false }) { askDiscard = false; onClose() }
        if (askDelete) {
            ConfirmDialog("Delete this note?", "It moves to Recently deleted, where you can restore it for 30 days.", "Delete", { askDelete = false }) {
                app.act { deleteNote(noteId) }
                app.undoable("Note deleted") { restoreNote(noteId) }
                askDelete = false
                onClose()
            }
        }
        if (moving) MoveNoteSheet(noteId, initial.text, onDismiss = { moving = false }) { onClose() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveNoteSheet(noteId: Long, @Suppress("UNUSED_PARAMETER") text: String, onDismiss: () -> Unit, onMoved: () -> Unit) {
    val app = LocalApp.current
    val all = rememberQuery { topicsByActivity() } ?: emptyList()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.navigationBarsPadding()) {
            item { Text("Move to", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            items(all, key = { it.topic.id }) { l ->
                ListItem(
                    headlineContent = { Text("${l.channel.name} › ${l.topic.name}") },
                    leadingContent = { TopicPic(l.topic.picture, l.topic.name, 32.dp) },
                    modifier = Modifier.clickable {
                        app.act { moveNote(noteId, l.topic.id) }
                        app.message("Moved to ${l.channel.name} › ${l.topic.name}")
                        onDismiss(); onMoved()
                    },
                )
            }
        }
    }
}

