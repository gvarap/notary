package app.vara

import android.app.Application
import android.content.Context
import app.vara.audio.VoicePlayer
import app.vara.backup.AndroidBackup
import app.vara.core.backup.BackupManager
import app.vara.core.store.VaraStore
import app.vara.data.AndroidSqlDriver
import app.vara.data.DraftStore
import app.vara.data.FileStore
import app.vara.data.SecretStore
import app.vara.data.SettingsRepo
import app.vara.extract.TextExtractor
import app.vara.notify.Notifications
import app.vara.reminders.ReminderScheduler
import app.vara.widget.QuickWidget
import app.vara.work.Jobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File

/** Everything the app shares, created once. */
class Graph(context: Context) {
    val driver = AndroidSqlDriver.openMain(context)
    val store = VaraStore(driver)
    val files = FileStore(context)
    val settings = SettingsRepo(context)
    val secrets = SecretStore(context)
    val drafts = DraftStore(context)
    val extractor = TextExtractor(context)
    val player = VoicePlayer()
    val reminders = ReminderScheduler(context, store)
    val backupManager = BackupManager(
        store = store,
        db = driver,
        filesDir = files.root,
        workDir = File(context.cacheDir, "backup-work"),
        openDriver = { AndroidSqlDriver.open(it) },
        appVersion = BuildConfig.VERSION_NAME,
    )
    val backup = AndroidBackup(context, backupManager, settings, secrets)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class VaraApp : Application() {
    lateinit var graph: Graph
        private set

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        Notifications.createChannels(this)
        Jobs.scheduleDaily(this)
        val g = graph
        g.scope.launch {
            g.reminders.rescheduleAll()
            Jobs.extractText(this@VaraApp)
        }
        // After every change: note the time, plan a backup, re-arm reminders, refresh the widget.
        g.scope.launch {
            g.store.changes.drop(1).collect { g.settings.markChanged(System.currentTimeMillis()) }
        }
        g.scope.launch {
            g.store.changes.drop(1).debounce(1500).collect {
                val s = g.settings.current()
                if (s.autoBackup && s.backupFolder != null) Jobs.backupSoon(this@VaraApp)
                g.reminders.rescheduleAll()
                Jobs.extractText(this@VaraApp)
                QuickWidget.refresh(this@VaraApp)
            }
        }
    }
}

val Context.graph: Graph get() = (applicationContext as VaraApp).graph
