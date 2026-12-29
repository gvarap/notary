package app.vara.ui.notes

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vara.core.model.ChannelSummary
import app.vara.core.model.Group
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.ui.LocalApp
import app.vara.ui.Screen
import app.vara.ui.rememberQuery
import app.vara.ui.common.Avatar
import app.vara.ui.common.ConfirmDialog
import app.vara.ui.common.CountBadge
import app.vara.ui.common.EmptyState
import app.vara.ui.common.Fmt
import app.vara.ui.common.PicIcons
import app.vara.ui.common.TextInputDialog
import app.vara.ui.theme.LocalDims
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class NotesData(val channels: List<ChannelSummary>, val groups: List<Group>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(header: @Composable () -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val data = rememberQuery { NotesData(channelSummaries(), groups()) }
    var reorder by remember { mutableStateOf(false) }
    var createMenu by remember { mutableStateOf(false) }
    var newChannel by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf<ChannelSummary?>(null) }
    var groupMenu by remember { mutableStateOf<Group?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = dims.screenPad, end = dims.screenPad, bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
            item { header() }
            if (data == null) return@LazyColumn
            val pinned = data.channels.filter { it.channel.pinned }.sortedBy { it.channel.pinnedPos }
            if (data.channels.isEmpty()) {
                item {
                    EmptyState(Icons.Rounded.Forum, "Make a channel for each subject, like Health or Java jobs, with topics inside.") {
                        Button(onClick = { newChannel = true }) { Text("New channel") }
                    }
                }
            }
            if (pinned.isNotEmpty()) {
                item(key = "pinhead") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PushPin, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pinned", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = { reorder = !reorder }) { Text(if (reorder) "Done" else "Reorder") }
                    }
                }
                items(pinned, key = { "p" + it.channel.id }) { c ->
                    if (reorder) {
                        val i = pinned.indexOf(c)
                        Row(Modifier.fillMaxWidth().padding(vertical = dims.rowPad), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.channel.picture, c.channel.name)
                            Spacer(Modifier.width(12.dp))
                            Text(c.channel.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { app.act { movePinned(c.channel.id, -1) } }, enabled = i > 0) { Icon(Icons.Rounded.ArrowUpward, "Move ${c.channel.name} up") }
                            IconButton(onClick = { app.act { movePinned(c.channel.id, 1) } }, enabled = i < pinned.lastIndex) { Icon(Icons.Rounded.ArrowDownward, "Move ${c.channel.name} down") }
                            IconButton(onClick = { app.act { unpinChannel(c.channel.id) } }) { Icon(Icons.Rounded.Close, "Unpin ${c.channel.name}") }
                        }
                    } else {
                        ChannelRow(c, onClick = { app.go(Screen.Channel(c.channel.id)) }, onLongClick = { channelMenu = c })
                    }
                }
            }
            for (g in data.groups) {
                val all = data.channels.filter { it.channel.groupId == g.id }
                val shown = all.filter { !it.channel.pinned }
                item(key = "g" + g.id) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { app.act { setGroupCollapsed(g.id, !g.collapsed) } }
                            .padding(top = if (dims.compact) 6.dp else 12.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ExpandMore, if (g.collapsed) "Expand" else "Collapse", tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp).rotate(if (g.collapsed) -90f else 0f))
                        Spacer(Modifier.width(8.dp))
                        Text(g.name, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        val pinnedCount = all.size - shown.size
                        Text(
                            "${all.size} channels" + if (pinnedCount > 0) ", $pinnedCount pinned" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(onClick = { groupMenu = g }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.MoreVert, "Group options", Modifier.size(18.dp)) }
                    }
                }
                if (!g.collapsed) {
                    if (shown.isEmpty()) item(key = "ge" + g.id) {
                        Text(
                            if (all.isEmpty()) "No channels in this group yet." else "All channels in this group are pinned at the top.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp),
                        )
                    }
                    items(shown, key = { "c" + it.channel.id }) { c ->
                        ChannelRow(c, onClick = { app.go(Screen.Channel(c.channel.id)) }, onLongClick = { channelMenu = c })
                    }
                }
            }
            val groupIds = data.groups.map { it.id }.toSet()
            val loose = data.channels.filter { !it.channel.pinned && (it.channel.groupId == null || it.channel.groupId !in groupIds) }
            if (loose.isNotEmpty()) {
                if (data.groups.isNotEmpty()) item(key = "loosehead") {
                    Text("Not in a group", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp))
                }
                items(loose, key = { "l" + it.channel.id }) { c ->
                    ChannelRow(c, onClick = { app.go(Screen.Channel(c.channel.id)) }, onLongClick = { channelMenu = c })
                }
            }
            if (data.channels.isNotEmpty() && pinned.isEmpty()) item {
                Text("Tip: long-press a channel to pin it. Pinned channels stay at the top, and you can pin as many as you like.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            }
        }
        ExtendedFloatingActionButton(
            onClick = { createMenu = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("New") },
            containerColor = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (createMenu) {
        ModalBottomSheet(onDismissRequest = { createMenu = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                ListItem(
                    headlineContent = { Text("New channel") }, supportingContent = { Text("A place for one subject, with topics inside") },
                    leadingContent = { Icon(Icons.Rounded.Forum, null) }, modifier = Modifier.clickable { createMenu = false; newChannel = true },
                )
                ListItem(
                    headlineContent = { Text("New group") }, supportingContent = { Text("Put related channels together") },
                    leadingContent = { Icon(Icons.Rounded.CreateNewFolder, null) }, modifier = Modifier.clickable { createMenu = false; newGroup = true },
                )
            }
        }
    }
    if (newChannel && data != null) NewChannelSheet(data.groups) { newChannel = false }
    if (newGroup && data != null) NewGroupSheet(data.channels) { newGroup = false }
    channelMenu?.let { c -> ChannelActions(c.channel.id, onDismiss = { channelMenu = null }) }
    groupMenu?.let { g -> GroupActions(g, isFirst = data?.groups?.firstOrNull()?.id == g.id, isLast = data?.groups?.lastOrNull()?.id == g.id) { groupMenu = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelRow(c: ChannelSummary, onClick: () -> Unit, onLongClick: () -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = dims.rowPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c.channel.picture, c.channel.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.channel.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (c.lastNoteText != null) "${c.lastNoteTopic}: ${c.lastNoteText}" else "${c.topicCount} topics, no notes yet",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(c.lastNoteAt?.let { Fmt.listStamp(app.context, it) } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.channel.pinned) Icon(Icons.Rounded.PushPin, "Pinned", tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(15.dp).padding(end = 2.dp))
                CountBadge(c.noteCount)
            }
        }
    }
}

/** Long-press menu for a channel: pin, picture, group, rename, delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelActions(channelId: Long, onDismiss: () -> Unit, onDeleted: () -> Unit = {}) {
    val app = LocalApp.current
    val channel = rememberQuery(channelId) { channel(channelId) } ?: return
    val groups = rememberQuery { groups() } ?: emptyList()
    var mode by remember { mutableStateOf("menu") }
    when (mode) {
        "menu" -> ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(channel.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ListItem(
                    headlineContent = { Text(if (channel.pinned) "Unpin from the top" else "Pin to the top") },
                    supportingContent = { Text(if (channel.pinned) "It goes back into its group" else "Shows first in Notes. Pin as many as you like") },
                    leadingContent = { Icon(Icons.Rounded.PushPin, null) },
                    modifier = Modifier.clickable {
                        app.act { if (channel.pinned) unpinChannel(channel.id) else pinChannel(channel.id) }
                        onDismiss()
                    },
                )
                ListItem(headlineContent = { Text("Change picture") }, supportingContent = { Text("A photo or an icon, so you spot it at a glance") },
                    leadingContent = { Avatar(channel.picture, channel.name, 28.dp) }, modifier = Modifier.clickable { mode = "pic" })
                ListItem(headlineContent = { Text("Move to another group") }, supportingContent = { Text("Now in " + (groups.firstOrNull { it.id == channel.groupId }?.name ?: "no group")) },
                    leadingContent = { Icon(Icons.Rounded.CreateNewFolder, null) }, modifier = Modifier.clickable { mode = "group" })
                ListItem(headlineContent = { Text("Rename") }, leadingContent = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                    modifier = Modifier.clickable { mode = "rename" })
                ListItem(headlineContent = { Text("Delete channel") }, supportingContent = { Text("Moves to Recently deleted for 30 days") },
                    leadingContent = { Icon(Icons.Rounded.Delete, null) }, modifier = Modifier.clickable { mode = "delete" })
            }
        }
        "pic" -> PictureSheet(true, channel.name, channel.picture, onChange = { p -> app.act { setChannelPicture(channel.id, p) } }, onDismiss = onDismiss)
        "group" -> GroupPicker(groups, channel.groupId, onDismiss) { gid -> app.act { setChannelGroup(channel.id, gid) }; onDismiss() }
        "rename" -> TextInputDialog("Rename channel", channel.name, onDismiss = onDismiss) { n -> app.act { renameChannel(channel.id, n) }; onDismiss() }
        "delete" -> ConfirmDialog(
            "Delete ${channel.name}?", "The channel, its topics and notes move to Recently deleted. You can restore them for 30 days.", "Delete",
            onDismiss = onDismiss,
        ) {
            app.act { deleteChannel(channel.id) }
            app.undoable("Deleted ${channel.name}") { restoreChannel(channel.id) }
            onDismiss(); onDeleted()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupPicker(groups: List<Group>, current: Long?, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Move to", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            (groups.map { it.id to it.name } + (null to "No group")).forEach { (id, name) ->
                ListItem(
                    headlineContent = { Text(name) },
                    leadingContent = { RadioButton(selected = id == current, onClick = null) },
                    modifier = Modifier.clickable { onPick(id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupActions(g: Group, isFirst: Boolean, isLast: Boolean, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var mode by remember { mutableStateOf("menu") }
    when (mode) {
        "menu" -> ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Text(g.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ListItem(headlineContent = { Text("Rename") }, modifier = Modifier.clickable { mode = "rename" })
                if (!isFirst) ListItem(headlineContent = { Text("Move up") }, leadingContent = { Icon(Icons.Rounded.ArrowUpward, null) },
                    modifier = Modifier.clickable { app.act { moveGroup(g.id, -1) }; onDismiss() })
                if (!isLast) ListItem(headlineContent = { Text("Move down") }, leadingContent = { Icon(Icons.Rounded.ArrowDownward, null) },
                    modifier = Modifier.clickable { app.act { moveGroup(g.id, 1) }; onDismiss() })
                ListItem(headlineContent = { Text("Delete group") }, supportingContent = { Text("Its channels stay, outside any group") },
                    modifier = Modifier.clickable { mode = "delete" })
            }
        }
        "rename" -> TextInputDialog("Rename group", g.name, onDismiss = onDismiss) { n -> app.act { renameGroup(g.id, n) }; onDismiss() }
        "delete" -> ConfirmDialog("Delete the group ${g.name}?", "Its channels and notes are kept and move to Not in a group.", "Delete", onDismiss) {
            app.act { deleteGroup(g.id) }; onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewChannelSheet(groups: List<Group>, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var name by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(groups.firstOrNull()?.id) }
    var created by remember { mutableStateOf<Long?>(null) }
    val hue = remember { PicIcons.hues.random() }
    val createdId = created
    if (createdId != null) {
        // Next step after creating: pick its picture.
        PictureSheet(true, name, Picture(PicKind.LETTER, hue = hue), onChange = { p -> app.act { setChannelPicture(createdId, p) } }) {
            onDismiss(); app.go(Screen.Channel(createdId))
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("New channel", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text("For example Diet or Kotlin jobs") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Text("Group", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (groups.map { it.id to it.name } + (null to "No group")).forEach { (id, n) ->
                Row(Modifier.fillMaxWidth().clickable { group = id }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = group == id, onClick = { group = id }); Text(n)
                }
            }
            Text("It starts with a General topic. Next you can pick its picture.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(enabled = name.isNotBlank(), onClick = {
                    val n = name.trim(); val g = group
                    app.graph.scope.launch {
                        val id = app.graph.store.addChannel(n, g, Picture(PicKind.LETTER, hue = hue))
                        withContext(Dispatchers.Main) { created = id }
                    }
                }) { Text("Create") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewGroupSheet(channels: List<ChannelSummary>, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var name by remember { mutableStateOf("") }
    val chosen = remember { mutableStateListOf<Long>() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            item {
                Text("New group", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text("For example Learning") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                if (channels.isNotEmpty()) Text("Channels to move into it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(channels, key = { it.channel.id }) { c ->
                val on = c.channel.id in chosen
                Row(Modifier.fillMaxWidth().clickable { if (on) chosen.remove(c.channel.id) else chosen.add(c.channel.id) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null); Spacer(Modifier.width(8.dp)); Avatar(c.channel.picture, c.channel.name, 32.dp); Spacer(Modifier.width(10.dp)); Text(c.channel.name)
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = name.isNotBlank(), onClick = {
                        val n = name.trim(); val ids = chosen.toList()
                        app.act {
                            val g = addGroup(n)
                            ids.forEach { setChannelGroup(it, g) }
                        }
                        onDismiss()
                    }) { Text("Create") }
                }
            }
        }
    }
}

