package app.vara.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.FileProvider
import app.vara.Graph
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.Entry
import app.vara.core.model.Note
import app.vara.data.Draft
import app.vara.data.DraftAttachment
import app.vara.core.store.VaraStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

sealed interface Screen {
    data object Diary : Screen
    data object Notes : Screen
    data object Search : Screen
    data class Channel(val id: Long) : Screen
    data class Topic(val id: Long, val focusNote: Long? = null) : Screen
    data object Settings : Screen
    data object Trash : Screen
}

enum class DiaryMode(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), QUARTER("Quarter") }

/** Navigation, the snackbar and helpers shared by every screen. */
class AppState(val graph: Graph, val context: Context, private val uiScope: CoroutineScope) {
    val stack = mutableStateListOf<Screen>(Screen.Diary)
    val snackbar = SnackbarHostState()

    var diaryDay by mutableStateOf(LocalDate.now())
    var diaryMode by mutableStateOf(DiaryMode.DAY)

    /** A request from outside (widget, shortcut) to open the new entry editor. */
    var pendingNewEntry by mutableStateOf(false)

    /** The editor open on top of everything, if any, and whether it came back from an unsaved draft. */
    var editor by mutableStateOf<Draft?>(null)
        private set
    var editorRestored by mutableStateOf(false)
        private set

    /** Which draft session the open editor writes to. */
    var editorSession = 0L
        private set

    fun openEditor(d: Draft, restored: Boolean = false) {
        editorSession = graph.drafts.open()
        editorRestored = restored
        editor = d
    }

    /** Closes the editor without saving, and drops its draft. */
    fun closeEditor() {
        editor = null
        val s = editorSession
        graph.scope.launch { graph.drafts.clear(s) }
    }

    /**
     * Closes the editor and saves [current]. The draft on disk is removed only after the save
     * is done, so nothing is lost if the app stops halfway; if the save fails, the editor opens
     * again with the writing in it.
     */
    fun saveEditor(current: Draft, block: VaraStore.() -> Unit) {
        editor = null
        val s = editorSession
        graph.scope.launch {
            graph.drafts.save(current, s)
            try {
                graph.store.block()
                graph.drafts.clear(s)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    toast("Couldn't save: ${e.message}. Your writing is still here.")
                    if (editor == null && graph.drafts.current == s) {
                        editorRestored = true
                        editor = current
                    }
                }
            }
        }
    }

    fun newEntry(day: LocalDate) = openEditor(Draft(kind = Draft.ENTRY, day = day.toString()))

    fun editEntry(e: Entry) = openEditor(
        Draft(Draft.ENTRY, id = e.id, day = e.day.toString(), text = e.text, originalText = e.text, starred = e.starred,
            createdAt = e.createdAt, attachments = e.attachments.map(DraftAttachment::of)),
    )

    fun openNote(n: Note) = openEditor(
        Draft(Draft.NOTE, id = n.id, text = n.text, originalText = n.text, pinned = n.pinned, remindAt = n.remindAt,
            createdAt = n.createdAt, attachments = n.attachments.map(DraftAttachment::of)),
    )

    fun openSummary(key: String, title: String) {
        uiScope.launch {
            val cur = withContext(Dispatchers.IO) { graph.store.summary(key) } ?: ""
            openEditor(Draft(Draft.SUMMARY, summaryKey = key, summaryTitle = title, text = cur, originalText = cur))
        }
    }

    val top: Screen get() = stack.last()
    val root: Screen get() = stack.first()

    fun go(s: Screen) {
        if (stack.last() != s) stack.add(s)
    }

    fun tab(s: Screen) {
        if (stack.size == 1 && stack[0] == s && s == Screen.Diary) {
            diaryDay = LocalDate.now(); diaryMode = DiaryMode.DAY
        }
        stack.clear(); stack.add(s)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun openDay(day: LocalDate) {
        diaryDay = day
        diaryMode = DiaryMode.DAY
        stack.clear(); stack.add(Screen.Diary)
    }

    fun openTopic(topicId: Long, noteId: Long? = null) {
        uiScope.launch {
            val loc = withContext(Dispatchers.IO) { graph.store.location(topicId) } ?: return@launch
            stack.clear()
            stack.add(Screen.Notes)
            stack.add(Screen.Channel(loc.channel.id))
            stack.add(Screen.Topic(topicId, noteId))
        }
    }

    /**
     * Runs a write off the main thread. Errors show as a message instead of crashing, and
     * [onError] runs on the main thread so a screen can put back what the user typed.
     */
    fun act(onError: (() -> Unit)? = null, block: VaraStore.() -> Unit) {
        graph.scope.launch {
            try {
                graph.store.block()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    toast("Couldn't save: ${e.message}")
                    onError?.invoke()
                }
            }
        }
    }

    /** Shows a message with Undo. */
    fun undoable(message: String, undo: VaraStore.() -> Unit) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) act(block = undo)
        }
    }

    fun message(text: String) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text, withDismissAction = true)
        }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /** Opens an attachment in another app: a link in the browser, a file in a viewer. */
    fun open(a: Attachment) {
        try {
            val intent = if (a.kind == AttachmentKind.LINK && a.url != null) {
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.url))
            } else {
                val f = a.file?.let(graph.files::file) ?: return
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("No app on this phone can open this")
        }
    }

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("No app on this phone can open this link")
        }
    }
}

val LocalApp = staticCompositionLocalOf<AppState> { error("No AppState") }

/** Reads from the store off the main thread and re-reads after every change. */
@Composable
fun <T> rememberQuery(vararg keys: Any?, query: VaraStore.() -> T): T? {
    val app = LocalApp.current
    val version by app.graph.store.changes.collectAsState()
    return produceState<T?>(null, version, *keys) {
        value = withContext(Dispatchers.IO) { app.graph.store.query() }
    }.value
}
