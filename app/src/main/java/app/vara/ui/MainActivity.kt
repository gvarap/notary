package app.vara.ui

import app.vara.ui.common.FitText
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.DensityMedium
import androidx.compose.material.icons.rounded.DensitySmall
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.vara.data.AppSettings
import app.vara.data.Draft
import app.vara.ui.diary.EntryEditor
import app.vara.ui.diary.SummaryEditor
import app.vara.ui.notes.NoteEditor
import androidx.compose.runtime.key
import app.vara.graph
import app.vara.ui.common.SaveChip
import app.vara.ui.common.SaveState
import app.vara.ui.diary.DiaryScreen
import app.vara.ui.notes.ChannelScreen
import app.vara.ui.notes.NotesScreen
import app.vara.ui.notes.TopicScreen
import app.vara.ui.search.SearchScreen
import app.vara.ui.settings.SettingsScreen
import app.vara.ui.settings.TrashScreen
import app.vara.ui.theme.LocalExtra
import app.vara.ui.theme.VaraTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var appState: AppState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val g = graph
        setContent {
            val settings by g.settings.flow.collectAsState(initial = null)
            val s = settings ?: return@setContent
            val scope = rememberCoroutineScope()
            val ctx = LocalContext.current
            val state = remember {
                AppState(g, ctx, scope).also { st ->
                    appState = st
                    // Writing that wasn't saved when the app last closed comes back in its editor.
                    g.drafts.load()?.let { d -> st.openEditor(d, restored = true) }
                    handle(intent, st)
                }
            }
            LaunchedEffect(s.appLock) {
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!s.appLock)
                AppLock.enabled = s.appLock
                if (s.appLock && AppLock.locked) authenticate()
            }
            VaraTheme(compact = s.compact) {
                CompositionLocalProvider(LocalApp provides state) {
                    Box(Modifier.fillMaxSize()) {
                        Root(state, s)
                        val locked = s.appLock && AppLock.locked
                        if (locked) LockScreen(onUnlock = { authenticate() })
                        val d = state.editor
                        if (d != null && !locked) {
                            key(d) {
                                when (d.kind) {
                                    Draft.ENTRY -> EntryEditor(d, state.editorRestored, state::closeEditor)
                                    Draft.NOTE -> NoteEditor(d, state.editorRestored, state::closeEditor)
                                    Draft.SUMMARY -> SummaryEditor(d, state.editorRestored, state::closeEditor)
                                    else -> state.closeEditor()
                                }
                            }
                        }
                    }
                }
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(AppLock.observer)
    }

    override fun onResume() {
        super.onResume()
        if (AppLock.enabled && AppLock.locked) authenticate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        appState?.let { handle(intent, it) }
    }

    private fun handle(intent: Intent?, state: AppState) {
        when (intent?.action) {
            ACTION_NEW_ENTRY -> { state.tab(Screen.Diary); state.pendingNewEntry = true }
            ACTION_OPEN_TOPIC -> intent.getLongExtra(EXTRA_TOPIC, -1).takeIf { it > 0 }?.let { state.openTopic(it) }
            ACTION_OPEN_BACKUP -> { state.tab(Screen.Diary); state.go(Screen.Settings) }
        }
        intent?.action = null
    }

    private var prompting = false

    private fun authenticate() {
        if (prompting) return
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            // No screen lock on the phone any more: don't lock the user out of their own data.
            AppLock.unlock()
            return
        }
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { prompting = false; AppLock.unlock() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Notary").setAllowedAuthenticators(auth).build(),
        )
    }

    companion object {
        const val ACTION_NEW_ENTRY = "app.vara.NEW_ENTRY"
        const val ACTION_OPEN_TOPIC = "app.vara.OPEN_TOPIC"
        const val ACTION_OPEN_BACKUP = "app.vara.OPEN_BACKUP"
        const val EXTRA_TOPIC = "topic"
    }
}

/** Locks the app when it has been in the background for a while. */
object AppLock {
    private const val GRACE_MS = 60_000L
    var enabled = false
    var locked by mutableStateOf(true)
        private set
    private var stoppedAt = 0L

    fun unlock() { locked = false }

    val observer = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) { stoppedAt = System.currentTimeMillis() }
        override fun onStart(owner: LifecycleOwner) {
            if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > GRACE_MS) locked = true
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
            Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("Notary is locked", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onUnlock) { Text("Unlock") }
        }
    }
}

@Composable
private fun Root(state: AppState, s: AppSettings) {
    val top = state.top
    BackHandler(enabled = state.stack.size > 1) { state.back() }
    val isRoot = state.stack.size == 1
    Scaffold(
        snackbarHost = { SnackbarHost(state.snackbar) },
        bottomBar = {
            if (isRoot) {
                NavigationBar {
                    listOf(
                        Triple(Screen.Diary, Icons.AutoMirrored.Rounded.MenuBook, "Diary"),
                        Triple(Screen.Notes, Icons.Rounded.Forum, "Notes"),
                        Triple(Screen.Search, Icons.Rounded.Search, "Search"),
                    ).forEach { (screen, icon, label) ->
                        NavigationBarItem(
                            selected = state.root == screen, onClick = { state.tab(screen) },
                            icon = { Icon(icon, null) }, label = { Text(label) },
                        )
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets.systemBars,
    ) { pad ->
        val applied = PaddingValues(top = pad.calculateTopPadding(), bottom = if (isRoot) pad.calculateBottomPadding() else 0.dp)
        Box(Modifier.fillMaxSize().padding(applied).consumeWindowInsets(applied)) {
            when (top) {
                Screen.Diary -> DiaryScreen(header = { TopHeader("Diary", s) })
                Screen.Notes -> NotesScreen(header = { TopHeader("Notes", s) })
                Screen.Search -> SearchScreen()
                is Screen.Channel -> ChannelScreen(top.id)
                is Screen.Topic -> TopicScreen(top.id, top.focusNote)
                Screen.Settings -> SettingsScreen()
                Screen.Trash -> TrashScreen()
            }
        }
    }
}

/** Title, where the data is safe, the density toggle and settings. Also shows the backup warning. */
@Composable
private fun TopHeader(title: String, s: AppSettings) {
    val app = LocalApp.current
    val now = System.currentTimeMillis()
    val stale = s.backupStale(now)
    val state = when {
        stale -> SaveState.STALE
        s.backupFolder != null && s.lastBackupAt >= s.lastChangeAt -> SaveState.BACKED_UP
        else -> SaveState.SAVED_ON_PHONE
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FitText(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            SaveChip(state) { app.go(Screen.Settings) }
            IconButton(onClick = { app.graph.scope.launch { app.graph.settings.setCompact(!s.compact) } }) {
                Icon(if (s.compact) Icons.Rounded.DensityMedium else Icons.Rounded.DensitySmall, if (s.compact) "Switch to comfortable layout" else "Switch to compact layout, fits more text")
            }
            IconButton(onClick = { app.go(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Backup and settings") }
        }
        if (stale) {
            val ex = LocalExtra.current
            Surface(color = ex.warnBg, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, null, tint = ex.star)
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("No backup for over 3 days", fontWeight = FontWeight.Medium, color = ex.onWarn, style = MaterialTheme.typography.bodyMedium)
                        Text("New notes are only on this phone until it backs up.", color = ex.onWarn, style = MaterialTheme.typography.bodySmall)
                    }
                    FilledTonalButton(onClick = { app.go(Screen.Settings) }) { Text("Back up") }
                }
            }
        }
    }
}

