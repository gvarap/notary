package app.vara.ui.notes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.ui.LocalApp
import app.vara.ui.common.Avatar
import app.vara.ui.common.PicIcons
import app.vara.ui.common.TopicPic
import app.vara.ui.common.hueColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a channel or topic picture: a photo, an icon or the first letter, and a colour. Changes apply at once. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PictureSheet(isChannel: Boolean, name: String, initial: Picture, onChange: (Picture) -> Unit, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var pic by remember { mutableStateOf(initial) }
    fun set(p: Picture) { pic = p; onChange(p) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val rel = withContext(Dispatchers.IO) { app.graph.files.importPicture(uri) }
            if (rel != null) set(pic.copy(kind = PicKind.PHOTO, file = rel)) else app.toast("That photo couldn't be read")
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Text(if (isChannel) "Channel picture" else "Topic picture", style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isChannel) Avatar(pic, name, 64.dp) else TopicPic(pic, name, 64.dp)
                Spacer(Modifier.width(14.dp))
                Text(name, style = MaterialTheme.typography.titleMedium)
            }
            // Wraps onto two lines with large text, so neither button is squeezed.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Choose a photo")
                }
                OutlinedButton(onClick = { set(pic.copy(kind = PicKind.LETTER, file = null)) }) {
                    Icon(Icons.Rounded.TextFields, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("First letter")
                }
            }
            Text("Or pick an icon", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PicIcons.all.forEach { (key, icon) ->
                    val on = pic.kind == PicKind.ICON && pic.icon == key
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { set(pic.copy(kind = PicKind.ICON, icon = key, file = null)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, key.replace('_', ' '), tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Text("Colour", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PicIcons.hues.forEach { h ->
                    val on = pic.hue == h
                    Box(
                        Modifier.size(36.dp)
                            .let { if (on) it.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else it }
                            .padding(if (on) 5.dp else 0.dp).clip(CircleShape).background(hueColor(h))
                            .clickable { set(pic.copy(hue = h)) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                Spacer(Modifier.weight(1f))
                Button(onClick = onDismiss) { Text("Done") }
            }
        }
    }
}
