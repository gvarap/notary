package app.vara.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.IconButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.TextFieldValue
import app.vara.ui.common.EditorLayout
import app.vara.ui.common.EditorTopBar
import app.vara.ui.common.FullScreenDialog
import app.vara.ui.diary.FocusOnOpen
import app.vara.ui.diary.WritingField
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.vara.core.model.NoteLocation
import app.vara.data.AppSettings
import app.vara.graph
import app.vara.ui.common.TopicPic
import app.vara.ui.theme.VaraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Opens when the user shares something to Notary from another app, and for the Quick note
 * shortcut. It saves to a topic or today's diary page, then closes.
 */
class ShareActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val quick = intent.action == ACTION_QUICK_NOTE
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        val g = graph
        lifecycleScope.launch {
            val s = g.settings.current()
            if (s.appLock) authenticate() else unlocked = true
        }
        setContent {
            val settings by g.settings.flow.collectAsState(initial = AppSettings())
            VaraTheme(compact = settings.compact) {
                if (unlocked) ShareSheet(quick, sharedText, subject, uris, settings.lastShareTopic, onDone = { finish() })
            }
        }
    }

    private fun authenticate() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { unlocked = true; return }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { finish() }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Notary").setAllowedAuthenticators(auth).build())
    }

    @Composable
    private fun ShareSheet(quick: Boolean, sharedText: String, subject: String, uris: List<Uri>, lastTopic: Long, onDone: () -> Unit) {
        val g = graph
        var note by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(if (quick) "" else sharedText)) }
        var choosing by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        var targetId by rememberSaveable { mutableStateOf<Long?>(null) }
        var targetChosen by rememberSaveable { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        val topics by produceState<List<NoteLocation>>(emptyList()) { value = withContext(Dispatchers.IO) { g.store.topicsByActivity() } }
        if (!targetChosen && topics.isNotEmpty()) {
            targetId = topics.firstOrNull { it.topic.id == lastTopic }?.topic?.id
            targetChosen = true
        }
        val target = topics.firstOrNull { it.topic.id == targetId }

        fun save() {
            if (saving) return
            if (note.text.isBlank() && uris.isEmpty()) { Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show(); return }
            saving = true
            val t = target
            lifecycleScope.launch {
                val where = try { withContext(Dispatchers.IO) {
                    // Copy shared files now: the permission to read them ends when this screen closes.
                    val atts = uris.mapNotNull { g.files.import(it) }
                    val text = buildString {
                        if (subject.isNotEmpty() && !note.text.contains(subject)) append(subject).append('\n')
                        append(note.text.trim())
                    }.trim()
                    if (t == null) {
                        g.store.addEntry(LocalDate.now(), text, attachments = atts)
                        "Diary, today"
                    } else {
                        g.store.addNote(t.topic.id, text, atts)
                        g.settings.setLastShareTopic(t.topic.id)
                        "${t.channel.name} › ${t.topic.name}"
                    }
                } } catch (e: Exception) {
                    // Keep the screen open with the text, so the user can try again.
                    Toast.makeText(this@ShareActivity, "Couldn't save: ${e.message}", Toast.LENGTH_LONG).show()
                    saving = false
                    return@launch
                }
                Toast.makeText(this@ShareActivity, "Saved to $where", Toast.LENGTH_SHORT).show()
                onDone()
            }
        }

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            EditorLayout(
                topBar = {
                    EditorTopBar(
                        title = if (quick) "Quick note" else "Save to Notary",
                        subtitle = if (uris.isNotEmpty()) "${uris.size} ${if (uris.size == 1) "file" else "files"} attached" else null,
                        onClose = onDone, confirmEnabled = !saving, onConfirm = ::save,
                    )
                },
                details = {
                    AssistChip(
                        onClick = { choosing = true },
                        label = { Text("Save to: " + (target?.let { "${it.channel.name} › ${it.topic.name}" } ?: "Diary, today"), maxLines = 1) },
                        leadingIcon = {
                            if (target != null) TopicPic(target.topic.picture, target.topic.name, 20.dp)
                            else Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp))
                        },
                        trailingIcon = { Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp)) },
                    )
                },
            ) {
                WritingField(note, { note = it }, if (quick) "Write it down before you forget" else "Add a few words (optional)", focus, minHeight = 160)
            }
        }
        FocusOnOpen(focus)
        if (choosing) {
            FullScreenDialog(onDismissRequest = { choosing = false }) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { choosing = false }) { Icon(Icons.Rounded.Close, "Close") }
                        Text("Save to", style = MaterialTheme.typography.titleMedium)
                    }
                    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        item {
                            Row(Modifier.fillMaxWidth().clickable { targetId = null; choosing = false }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp)) {
                                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.padding(6.dp).size(22.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Text("Diary", fontWeight = FontWeight.Medium); Text(", today")
                            }
                        }
                        items(topics, key = { it.topic.id }) { l ->
                            Row(Modifier.fillMaxWidth().clickable { targetId = l.topic.id; choosing = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                TopicPic(l.topic.picture, l.topic.name, 34.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(l.channel.name, fontWeight = FontWeight.Medium); Text(" › ${l.topic.name}")
                            }
                        }
                        if (topics.isEmpty()) item { Text("Make channels in Notary to save notes into topics.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_QUICK_NOTE = "app.vara.QUICK_NOTE"
    }
}

