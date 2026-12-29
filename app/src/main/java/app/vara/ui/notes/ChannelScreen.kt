package app.vara.ui.notes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.model.TopicSummary
import app.vara.ui.LocalApp
import app.vara.ui.Screen
import app.vara.ui.rememberQuery
import app.vara.ui.common.Avatar
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.CountBadge
import app.vara.ui.common.Fmt
import app.vara.ui.common.TextInputDialog
import app.vara.ui.common.TopicPic
import app.vara.ui.theme.LocalDims
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(channelId: Long) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val channel = rememberQuery(channelId) { channel(channelId) }
    val topics = rememberQuery(channelId) { topicSummaries(channelId) } ?: emptyList()
    val groups = rememberQuery { groups() } ?: emptyList()
    var menu by remember { mutableStateOf(false) }
    var pickGroup by remember { mutableStateOf(false) }
    var newTopic by remember { mutableStateOf(false) }
    var topicMenu by remember { mutableStateOf<TopicSummary?>(null) }
    var createdTopic by remember { mutableStateOf<Pair<Long, String>?>(null) }

    if (channel == null) return
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Avatar(channel.picture, channel.name, 40.dp, onClick = { menu = true })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text("${topics.size} topics · ${topics.sumOf { it.noteCount }} notes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Channel options") }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = dims.screenPad, vertical = 0.dp), modifier = Modifier.weight(1f)) {
            item {
                AssistChip(
                    onClick = { pickGroup = true },
                    label = { Text(groups.firstOrNull { it.id == channel.groupId }?.name ?: "Not in a group") },
                    leadingIcon = { Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp)) },
                )
            }
            items(topics, key = { it.topic.id }) { t -> TopicRow(t, onClick = { app.go(Screen.Topic(t.topic.id)) }, onLongClick = { topicMenu = t }) }
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { newTopic = true }.padding(horizontal = 4.dp, vertical = dims.rowPad),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(dims.topicPic).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(dims.topicPic * 0.3f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("New topic", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            }
            item { Spacer(Modifier.size(32.dp).navigationBarsPadding()) }
        }
    }

    if (menu) ChannelActions(channelId, onDismiss = { menu = false }, onDeleted = { app.back() })
    if (pickGroup) GroupPicker(groups, channel.groupId, { pickGroup = false }) { gid -> app.act { setChannelGroup(channelId, gid) }; pickGroup = false }
    if (newTopic) TextInputDialog("New topic", label = "Topic name", confirm = "Create", onDismiss = { newTopic = false }) { name ->
        newTopic = false
        app.graph.scope.launch {
            val id = app.graph.store.addTopic(channelId, name, Picture(PicKind.ICON, "tag", channel.picture.hue))
            withContext(Dispatchers.Main) { createdTopic = id to name }
        }
    }
    createdTopic?.let { (id, name) ->
        PictureSheet(false, name, Picture(PicKind.ICON, "tag", channel.picture.hue), onChange = { p -> app.act { setTopicPicture(id, p) } }) {
            createdTopic = null
            app.go(Screen.Topic(id))
        }
    }
    topicMenu?.let { t -> TopicActions(t, isFirst = topics.firstOrNull() == t, isLast = topics.lastOrNull() == t) { topicMenu = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopicRow(t: TopicSummary, onClick: () -> Unit, onLongClick: () -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = dims.rowPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopicPic(t.topic.picture, t.topic.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.topic.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.lastNoteText ?: "No notes yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t.lastNoteAt?.let { Fmt.listStamp(app.context, it) } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CountBadge(t.noteCount)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopicActions(t: TopicSummary, isFirst: Boolean, isLast: Boolean, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var mode by remember { mutableStateOf("menu") }
    val topic = t.topic
    when (mode) {
        "menu" -> ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(topic.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ListItem(headlineContent = { Text("Change picture") }, leadingContent = { TopicPic(topic.picture, topic.name, 28.dp) }, modifier = Modifier.clickable { mode = "pic" })
                ListItem(headlineContent = { Text("Rename") }, leadingContent = { Icon(Icons.Rounded.DriveFileRenameOutline, null) }, modifier = Modifier.clickable { mode = "rename" })
                if (!isFirst) ListItem(headlineContent = { Text("Move up") }, leadingContent = { Icon(Icons.Rounded.ArrowUpward, null) },
                    modifier = Modifier.clickable { app.act { moveTopic(topic.id, -1) }; onDismiss() })
                if (!isLast) ListItem(headlineContent = { Text("Move down") }, leadingContent = { Icon(Icons.Rounded.ArrowDownward, null) },
                    modifier = Modifier.clickable { app.act { moveTopic(topic.id, 1) }; onDismiss() })
                ListItem(headlineContent = { Text("Delete topic") }, supportingContent = { Text("Moves to Recently deleted for 30 days") },
                    leadingContent = { Icon(Icons.Rounded.Delete, null) }, modifier = Modifier.clickable { mode = "delete" })
            }
        }
        "pic" -> PictureSheet(false, topic.name, topic.picture, onChange = { p -> app.act { setTopicPicture(topic.id, p) } }, onDismiss = onDismiss)
        "rename" -> TextInputDialog("Rename topic", topic.name, onDismiss = onDismiss) { n -> app.act { renameTopic(topic.id, n) }; onDismiss() }
        "delete" -> ConfirmDialog("Delete ${topic.name}?", "The topic and its ${t.noteCount} notes move to Recently deleted for 30 days.", "Delete", onDismiss) {
            app.act { deleteTopic(topic.id) }
            app.undoable("Deleted ${topic.name}") { restoreTopic(topic.id) }
            onDismiss()
        }
    }
}
