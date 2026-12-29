package app.vara.ui.settings

import app.vara.ui.common.FitText
import app.vara.ui.diary.FocusOnOpen
import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DensityMedium
import androidx.compose.material.icons.rounded.DensitySmall
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import app.vara.BuildConfig
import app.vara.core.backup.BackupManifest
import app.vara.core.backup.BackupNames
import app.vara.core.backup.PasswordRequiredException
import app.vara.core.backup.WrongPasswordException
import app.vara.core.model.TrashItem
import app.vara.data.AppSettings
import app.vara.ui.LocalApp
import app.vara.ui.Screen
import app.vara.ui.rememberQuery
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.EmptyState
import app.vara.ui.common.Fmt
import app.vara.ui.common.FormScreen
import androidx.compose.ui.focus.focusRequester
import app.vara.ui.common.SectionLabel
import app.vara.ui.theme.LocalExtra
import app.vara.widget.QuickWidgetReceiver
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val g = app.graph
    val scope = rememberCoroutineScope()
    val s by g.settings.flow.collectAsState(initial = AppSettings())
    val counts = rememberQuery { counts() }
    var busy by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var askOpenPassword by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var confirmRestore by remember { mutableStateOf<Pair<Uri, Pair<BackupManifest, String?>>?>(null) }
    var exportAsk by remember { mutableStateOf(false) }
    var pendingExportPw by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()

    fun run(label: String, block: suspend () -> Unit) {
        scope.launch {
            busy = label
            try { block() } catch (e: Exception) { app.toast(e.message ?: "Something went wrong") } finally { busy = null }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { app.context.contentResolver.takePersistableUriPermission(uri, flags) }
            val name = DocumentFile.fromTreeUri(app.context, uri)?.name ?: "Chosen folder"
            scope.launch {
                g.settings.setBackupFolder(uri.toString(), name)
                g.settings.setAutoBackup(true)
                run("Backing up…") { g.backup.backupToFolder(); app.message("Backed up to $name") }
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val pw = pendingExportPw?.toCharArray()
            run("Exporting…") {
                val m = g.backup.exportTo(uri, pw)
                app.message("Saved ${m.entries} entries, ${m.notes} notes and ${m.files.size - 1} files")
            }
        }
        pendingExportPw = null
    }
    var pageAsk by remember { mutableStateOf(false) }
    val pagePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) run("Making the page…") {
            val r = g.backup.exportPage(uri, g.store, g.files.root, BuildConfig.VERSION_NAME)
            app.message("Saved ${r.entries} entries, ${r.notes} notes and ${r.photos} photos. Open the file in Chrome to read it.")
        }
    }
    fun inspectAndConfirm(uri: Uri, pw: String?) {
        run("Reading the backup…") {
            try {
                val m = g.backup.inspect(uri, pw?.toCharArray())
                confirmRestore = uri to (m to pw)
            } catch (e: PasswordRequiredException) {
                askOpenPassword = { p -> askOpenPassword = null; inspectAndConfirm(uri, p) }
            } catch (e: WrongPasswordException) {
                app.toast("That password didn't open the backup")
                askOpenPassword = { p -> askOpenPassword = null; inspectAndConfirm(uri, p) }
            }
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) inspectAndConfirm(uri, null) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Backup and settings", style = MaterialTheme.typography.titleLarge)
        }
        busy?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.weight(1f)) {
            item {
                val stale = s.backupStale(now)
                val ex = LocalExtra.current
                Surface(
                    color = if (stale || s.backupFolder == null) ex.warnBg else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Row(Modifier.padding(18.dp)) {
                        Icon(if (stale || s.backupFolder == null) Icons.Rounded.Warning else Icons.Rounded.CloudDone, null, Modifier.size(32.dp))
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                when {
                                    s.backupFolder == null -> "Set up a backup"
                                    stale -> "Backup needs attention"
                                    else -> "Everything is safe"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val c = counts
                            Text(
                                when {
                                    s.backupFolder == null -> "Everything is saved on this phone. Choose a backup folder, such as one in Google Drive, so nothing is lost if the phone is."
                                    stale -> "Nothing has been backed up for over 3 days. Everything is still saved on this phone."
                                    c != null -> "${c.entries} diary entries, ${c.notes} notes and ${c.attachments} attachments are saved on this phone and backed up."
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            s.lastBackupError?.let { Text("Last backup failed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }

            item { SectionLabel("Display") }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !s.compact, onClick = { scope.launch { g.settings.setCompact(false) } }, shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = { Icon(Icons.Rounded.DensityMedium, null, Modifier.size(18.dp)) }) { FitText("Comfortable") }
                    SegmentedButton(selected = s.compact, onClick = { scope.launch { g.settings.setCompact(true) } }, shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = { Icon(Icons.Rounded.DensitySmall, null, Modifier.size(18.dp)) }) { FitText("Compact") }
                }
                Text("Compact uses smaller text and almost no borders or spacing, so more fits on one screen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            }

            item { SectionLabel("Phone features") }
            item {
                val bm = BiometricManager.from(app.context)
                val can = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
                SwitchRow(Icons.Rounded.Fingerprint, "App lock", if (can) "Fingerprint, face or your phone's PIN when you open Notary. Also hides it in recent apps." else "Set up a screen lock in Android settings first", s.appLock, enabled = can) {
                    scope.launch { g.settings.setAppLock(it) }
                }
                InfoRow(Icons.Rounded.Share, "Share from other apps", "In any app, tap Share and pick Notary to save a link, photo, file or text to a topic or the diary.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InfoRow(Icons.Rounded.Widgets, "Home screen widget", "One tap to a new diary entry or a quick note. Long-press the app icon for the same shortcuts.", Modifier.weight(1f))
                    val awm = AppWidgetManager.getInstance(app.context)
                    if (awm.isRequestPinAppWidgetSupported) {
                        FilledTonalButton(onClick = { awm.requestPinAppWidget(ComponentName(app.context, QuickWidgetReceiver::class.java), null, null) }) { Text("Add") }
                    }
                }
                val notifOk = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(app.context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (!notifOk) {
                    ActionRow(Icons.Rounded.Notifications, "Allow notifications", "Needed for reminders and backup warnings", "Allow") {
                        notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (!g.reminders.canExact()) {
                    ActionRow(Icons.Rounded.Alarm, "Exact reminder times", "Without this, Android may show reminders a few minutes late", "Allow") {
                        runCatching {
                            app.context.startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${app.context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }
            }

            item { SectionLabel("Backup") }
            item {
                ActionRow(
                    Icons.Rounded.FolderOpen, "Backup folder",
                    s.backupFolderName?.let { "$it. Pick a folder in Google Drive to keep a copy in the cloud." }
                        ?: "Not chosen. Pick a folder on this phone, or in Google Drive to keep a copy in the cloud.",
                    if (s.backupFolder == null) "Choose" else "Change",
                ) { folderPicker.launch(null) }
                SwitchRow(Icons.Rounded.CloudSync, "Automatic backup", "Backs up about 10 minutes after changes, and once a day", s.autoBackup, enabled = s.backupFolder != null) {
                    scope.launch { g.settings.setAutoBackup(it) }
                }
                SwitchRow(Icons.Rounded.Lock, "Encrypt backups with a password", "Only someone with the password can read them, even in the cloud", s.encryptBackup) { on ->
                    if (on) askPassword = { pw ->
                        g.secrets.setBackupPassword(pw)
                        scope.launch { g.settings.setEncryptBackup(true) }
                        askPassword = null
                    } else scope.launch { g.settings.setEncryptBackup(false) }
                }
                if (s.encryptBackup) {
                    TextButton(onClick = {
                        askPassword = { pw -> g.secrets.setBackupPassword(pw); askPassword = null; app.message("Password changed. New backups use it.") }
                    }, modifier = Modifier.padding(start = 44.dp)) { Text("Change password") }
                }
                SwitchRow(Icons.Rounded.Image, "Include photos and files", "Full quality, nothing compressed", s.includeFiles) { scope.launch { g.settings.setIncludeFiles(it) } }
                SwitchRow(Icons.Rounded.Warning, "Backup health check", "Warn me if nothing is backed up for 3 days", s.healthCheck) { scope.launch { g.settings.setHealthCheck(it) } }
                ActionRow(Icons.Rounded.Backup, "Last backup", if (s.lastBackupAt > 0) Fmt.ago(now, s.lastBackupAt) + " · " + Fmt.whenFull(app.context, s.lastBackupAt) else "Never", "Back up now") {
                    if (s.backupFolder == null) folderPicker.launch(null)
                    else run("Backing up…") { g.backup.backupToFolder(); app.message("Backup finished. Everything is up to date.") }
                }
            }

            item { SectionLabel("Your data") }
            item {
                ActionRow(Icons.Rounded.Download, "Export everything", "Diary, notes and all original files in one backup file you can keep anywhere", "Export") { exportAsk = true }
                ActionRow(Icons.Rounded.Language, "Export as a web page", "Read your diary and notes in any browser, photos included", "Export") { pageAsk = true }
                ActionRow(Icons.Rounded.Restore, "Restore from backup", "Bring everything back, for example on a new phone", "Restore") {
                    restorePicker.launch(arrayOf("*/*"))
                }
                ActionRow(Icons.Rounded.Delete, "Recently deleted", "Anything deleted stays here for 30 days", "Open") { app.go(Screen.Trash) }
            }
            item {
                InfoRow(Icons.Rounded.Info, "Notary ${BuildConfig.VERSION_NAME}", "Everything is saved on this phone the moment you type it. Notary has no internet access: your data leaves the phone only in the backups you choose.")
                Spacer(Modifier.size(24.dp).navigationBarsPadding())
            }
        }
    }

    askPassword?.let { done -> PasswordDialog(confirm = true, onDismiss = { askPassword = null }, onDone = done) }
    askOpenPassword?.let { done -> PasswordDialog(confirm = false, onDismiss = { askOpenPassword = null }, onDone = done) }
    if (exportAsk) {
        AlertDialog(
            onDismissRequest = { exportAsk = false },
            title = { Text("Protect the file with a password?") },
            text = { Text("With a password, only someone who knows it can open this backup.") },
            confirmButton = {
                TextButton(onClick = {
                    exportAsk = false
                    askPassword = { pw -> askPassword = null; pendingExportPw = pw; exportPicker.launch(exportName()) }
                }) { Text("Use a password") }
            },
            dismissButton = { TextButton(onClick = { exportAsk = false; pendingExportPw = null; exportPicker.launch(exportName()) }) { Text("No password") } },
        )
    }
    if (pageAsk) {
        AlertDialog(
            onDismissRequest = { pageAsk = false },
            title = { Text("Export as a web page?") },
            text = {
                Text(
                    "Notary saves one .html file that opens in Chrome on your phone or computer, with your diary, summaries, notes and photos. " +
                        "It has no password, so anyone who gets the file can read it. It's for reading only: to move your data back into Notary, use Export everything.",
                )
            },
            confirmButton = { TextButton(onClick = { pageAsk = false; pagePicker.launch(BackupNames.pageName(LocalDate.now())) }) { Text("Export") } },
            dismissButton = { TextButton(onClick = { pageAsk = false }) { Text("Cancel") } },
        )
    }
    confirmRestore?.let { (uri, mp) ->
        val (m, pw) = mp
        ConfirmDialog(
            title = "Replace everything with this backup?",
            text = "It has ${m.entries} diary entries, ${m.notes} notes and ${m.channels} channels, from ${Fmt.whenFull(app.context, m.createdAt)}. " +
                "What's on this phone now is replaced. A copy of it is kept inside the app first, just in case.",
            confirm = "Replace",
            onDismiss = { confirmRestore = null },
        ) {
            confirmRestore = null
            run("Restoring…") {
                val r = g.backup.restore(uri, pw?.toCharArray())
                g.reminders.rescheduleAll()
                app.message(if (r.missingFiles > 0) "Restored. ${r.missingFiles} files weren't in the backup." else "Restored everything from the backup")
            }
        }
    }
}

private fun exportName() = BackupNames.exportName(LocalDate.now())

@Composable
private fun PasswordDialog(confirm: Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 6 && (!confirm || a == b)
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    FormScreen(
        if (confirm) "Backup password" else "This backup has a password", "OK",
        if (confirm) ok else a.isNotEmpty(), onDismiss, onConfirm = { onDone(a) },
    ) {
        OutlinedTextField(a, { a = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().then(androidx.compose.ui.Modifier.focusRequester(focus)))
        if (confirm) {
            OutlinedTextField(b, { b = it }, label = { Text("Type it again") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Text("At least 6 characters. If you forget it, the backups can't be opened, so keep it somewhere safe.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    FocusOnOpen(focus)
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, sub: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, sub: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, sub: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TrashScreen() {
    val app = LocalApp.current
    val items = rememberQuery { trash() } ?: emptyList()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Recently deleted", style = MaterialTheme.typography.titleLarge)
        }
        Text("Deleted items are removed for good after 30 days.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        if (items.isEmpty()) {
            EmptyState(Icons.Rounded.Delete, "Nothing here.")
        }
        LazyColumn(contentPadding = PaddingValues(12.dp)) {
            items(items, key = { it.type.name + it.id }) { t: TrashItem ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                        val daysLeft = 30 - ((System.currentTimeMillis() - t.deletedAt) / 86_400_000L).toInt()
                        Text("Deleted ${Fmt.relDay(Fmt.day(t.deletedAt))} · ${daysLeft.coerceAtLeast(0)} days left", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = { app.act { restore(t) }; app.message("Restored") }) { Text("Restore") }
                }
            }
        }
    }
}
