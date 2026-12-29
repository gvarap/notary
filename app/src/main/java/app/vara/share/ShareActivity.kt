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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ShareSheet(quick: Boolean, sharedText: String, subject: String, uris: List<Uri>, lastTopic: Long, onDone: () -> Unit) {
        val g = graph
        var note by remember { mutableStateOf(if (quick) "" else sharedText) }
        var showAll by remember { mutableStateOf(false) }
        var saving by remember { mutableStateOf(false) }
        val topics by produceState<List<NoteLocation>>(emptyList()) { value = withContext(Dispatchers.IO) { g.store.topicsByActivity() } }
        val ordered = remember(topics, lastTopic) { topics.sortedByDescending { it.topic.id == lastTopic } }
        val shown = if (showAll) ordered else ordered.take(5)

        fun save(target: NoteLocation?) {
            if (saving) return
            if (note.isBlank() && uris.isEmpty()) { Toast.makeText(this, "Write something first", Toast.LENGTH_SHORT).show(); return }
            saving = true
            lifecycleScope.launch {
                val where = withContext(Dispatchers.IO) {
                    // Copy shared files now: the permission to read them ends when this screen closes.
                    val atts = uris.mapNotNull { g.files.import(it) }.toMutableList()
                    val text = buildString {
                        if (subject.isNotEmpty() && !note.contains(subject)) append(subject).append('\n')
                        append(note.trim())
                    }.trim()
                    if (target == null) {
                        g.store.addEntry(LocalDate.now(), text, attachments = atts)
                        "Diary, today"
                    } else {
                        g.store.addNote(target.topic.id, text, atts)
                        g.settings.setLastShareTopic(target.topic.id)
                        "${target.channel.name} › ${target.topic.name}"
                    }
                }
                Toast.makeText(this@ShareActivity, "Saved to $where", Toast.LENGTH_SHORT).show()
                onDone()
            }
        }

        ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LazyColumn(Modifier.padding(horizontal = 20.dp).imePadding().navigationBarsPadding()) {
                item {
                    Text(if (quick) "Quick note" else "Save to Notary", style = MaterialTheme.typography.headlineSmall)
                    if (uris.isNotEmpty()) {
                        Text("${uris.size} ${if (uris.size == 1) "file" else "files"} attached", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedTextField(
                        note, { note = it },
                        placeholder = { Text(if (quick) "Write it down before you forget" else "Add a few words (optional)") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = if (quick) 110.dp else 70.dp).padding(vertical = 10.dp),
                    )
                    Text("Save to", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                item {
                    Row(Modifier.fillMaxWidth().clickable { save(null) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.padding(6.dp).size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("Diary", fontWeight = FontWeight.Medium); Text(", today")
                    }
                }
                items(shown, key = { it.topic.id }) { l ->
                    Row(Modifier.fillMaxWidth().clickable { save(l) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TopicPic(l.topic.picture, l.topic.name, 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(l.channel.name, fontWeight = FontWeight.Medium); Text(" › ${l.topic.name}")
                    }
                }
                item {
                    if (ordered.size > 5) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show fewer" else "Choose another topic") }
                    if (topics.isEmpty()) Text("Make channels in Notary to save notes into topics.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(16.dp))
                }
            }
        }
    }

    companion object {
        const val ACTION_QUICK_NOTE = "app.vara.QUICK_NOTE"
    }
}

