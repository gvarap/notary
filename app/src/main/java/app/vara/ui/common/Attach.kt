package app.vara.ui.common

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.vara.audio.VoiceRecorder
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.ui.LocalApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens the pickers for photos, files, links, voice notes and dictation, and hands back the results. */
class AttachController internal constructor(
    val photo: () -> Unit,
    val file: () -> Unit,
    val link: () -> Unit,
    val voice: () -> Unit,
    val dictate: () -> Unit,
)

@Composable
fun rememberAttachController(onAdd: (Attachment) -> Unit, onDictated: (String) -> Unit): AttachController {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var showLink by remember { mutableStateOf(false) }
    var showVoice by remember { mutableStateOf(false) }

    fun importAll(uris: List<android.net.Uri>, kind: AttachmentKind?) {
        scope.launch {
            var failed = 0
            for (u in uris) {
                val a = withContext(Dispatchers.IO) { app.graph.files.import(u, kind) }
                if (a != null) onAdd(a) else failed++
            }
            if (failed > 0) app.toast("$failed file(s) couldn't be read")
        }
    }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { importAll(it, AttachmentKind.IMAGE) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { importAll(it, null) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) showVoice = true else app.toast("Notary needs the microphone to record voice notes")
    }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onDictated)
    }

    if (showLink) LinkDialog(onDismiss = { showLink = false }) { onAdd(it); showLink = false }
    if (showVoice) VoiceDialog(onDismiss = { showVoice = false }) { onAdd(it); showVoice = false }

    return remember {
        AttachController(
            photo = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            file = { files.launch(arrayOf("*/*")) },
            link = { showLink = true },
            voice = {
                if (ContextCompat.checkSelfPermission(app.context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) showVoice = true
                else mic.launch(Manifest.permission.RECORD_AUDIO)
            },
            dictate = {
                try {
                    speech.launch(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak, and Notary types it"),
                    )
                } catch (e: Exception) {
                    app.toast("Speech to text isn't available on this phone")
                }
            },
        )
    }
}

/** Icon buttons for the toolbar above the keyboard in the full-screen editors. */
@Composable
fun androidx.compose.foundation.layout.RowScope.AttachToolbar(c: AttachController, onChecklist: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    ToolIcon(Icons.Rounded.AddPhotoAlternate, "Add photo", c.photo)
    ToolIcon(Icons.Rounded.AttachFile, "Attach file", c.file)
    ToolIcon(Icons.Rounded.AddLink, "Add link", c.link)
    ToolIcon(Icons.Rounded.Mic, "Record voice note", c.voice)
    ToolIcon(Icons.Rounded.RecordVoiceOver, "Speak to type", c.dictate)
    ToolIcon(Icons.Rounded.CheckBox, "Add checklist item", onChecklist)
    extra?.invoke()
}

@Composable
fun ToolIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The row of attach buttons under an editor. */
@Composable
fun AttachButtons(c: AttachController, onChecklist: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTonal("Photo", Icons.Rounded.AddPhotoAlternate, c.photo)
        SmallTonal("File", Icons.Rounded.AttachFile, c.file)
        SmallTonal("Link", Icons.Rounded.AddLink, c.link)
        SmallTonal("Voice", Icons.Rounded.Mic, c.voice)
        SmallTonal("Speak", Icons.Rounded.RecordVoiceOver, c.dictate)
        SmallTonal("Checklist", Icons.Rounded.CheckBox, onChecklist)
    }
}

@Composable
private fun SmallTonal(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp), modifier = Modifier.height(36.dp)) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(label, fontSize = 13.sp)
    }
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onAdd: (Attachment) -> Unit) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    fun add() {
        val u = url.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        val host = u.removePrefix("https://").removePrefix("http://").substringBefore('/')
        onAdd(Attachment(kind = AttachmentKind.LINK, url = u, name = title.trim().ifEmpty { host }, extractState = Attachment.EXTRACT_NONE))
    }
    FormScreen("Add a link", "Add", url.isNotBlank(), onDismiss, ::add) {
        OutlinedTextField(url, { url = it }, label = { Text("Link address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().focusRequester(focus))
        OutlinedTextField(title, { title = it }, label = { Text("Title (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
}

@Composable
private fun VoiceDialog(onDismiss: () -> Unit, onAdd: (Attachment) -> Unit) {
    val app = LocalApp.current
    val recorder = remember { VoiceRecorder(app.context) }
    val target = remember { app.graph.files.newVoiceFile() }
    var elapsed by remember { mutableLongStateOf(0L) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            recorder.start(target.second)
        } catch (e: Exception) {
            failed = true
        }
        while (true) {
            elapsed = recorder.elapsedMs(); delay(200)
        }
    }
    DisposableEffect(Unit) { onDispose { if (recorder.isRecording) recorder.cancel() } }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Voice note") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (failed) {
                    Text("The microphone couldn't start. Another app may be using it.")
                } else {
                    Waveform(active = true, modifier = Modifier.fillMaxWidth(), bars = 30)
                    Spacer(Modifier.height(12.dp))
                    Text(Fmt.duration(elapsed), style = MaterialTheme.typography.headlineMedium)
                    Text("Recording…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(enabled = !failed, onClick = {
                val ms = recorder.stop()
                if (ms != null && ms >= 500) {
                    onAdd(
                        Attachment(
                            kind = AttachmentKind.VOICE, file = target.first, name = "Voice note", mime = "audio/mp4",
                            size = target.second.length(), durationMs = ms, extractState = Attachment.EXTRACT_NONE,
                        ),
                    )
                } else {
                    target.second.delete()
                    app.toast("The recording was too short")
                    onDismiss()
                }
            }) {
                Icon(Icons.Rounded.Stop, null)
                Spacer(Modifier.size(6.dp))
                Text("Stop and add")
            }
        },
        dismissButton = { TextButton(onClick = { recorder.cancel(); onDismiss() }) { Text("Cancel") } },
    )
}

/** Attachments waiting to be saved with an entry or note, each with a remove button. */
@Composable
fun PendingAttachments(list: List<Attachment>, onRemove: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (list.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        list.forEachIndexed { i, a -> AttachmentChip(a, onRemove = { onRemove(i) }) }
    }
}
