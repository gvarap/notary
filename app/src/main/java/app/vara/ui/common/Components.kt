package app.vara.ui.common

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.PicKind
import app.vara.core.model.Picture
import app.vara.core.text.TextTools
import app.vara.ui.LocalApp
import app.vara.ui.theme.LocalDims
import app.vara.ui.theme.LocalExtra
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

fun hueColor(hue: Int, s: Float = 0.45f, l: Float = 0.44f) = Color(ColorUtils.HSLToColor(floatArrayOf(hue.toFloat(), s, l)))

/** A channel picture: a photo, an icon or the first letter, in a circle. */
@Composable
fun Avatar(picture: Picture, name: String, size: Dp = LocalDims.current.avatar, onClick: (() -> Unit)? = null) {
    PictureBox(picture, name, size, CircleShape, hueColor(picture.hue), Color.White, onClick)
}

/** A topic picture: like a channel picture, in a rounded square with softer colours. */
@Composable
fun TopicPic(picture: Picture, name: String, size: Dp = LocalDims.current.topicPic, onClick: (() -> Unit)? = null) {
    val dark = MaterialTheme.colorScheme.surface.let { (it.red + it.green + it.blue) / 3 < 0.5f }
    val bg = if (dark) hueColor(picture.hue, 0.28f, 0.26f) else hueColor(picture.hue, 0.6f, 0.9f)
    val fg = if (dark) hueColor(picture.hue, 0.6f, 0.84f) else hueColor(picture.hue, 0.55f, 0.28f)
    PictureBox(picture, name, size, RoundedCornerShape(size * 0.3f), bg, fg, onClick)
}

@Composable
private fun PictureBox(p: Picture, name: String, size: Dp, shape: androidx.compose.ui.graphics.Shape, bg: Color, fg: Color, onClick: (() -> Unit)?) {
    val app = LocalApp.current
    Box(
        Modifier.size(size).clip(shape).background(bg).let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center,
    ) {
        val file = if (p.kind == PicKind.PHOTO) p.file?.let(app.graph.files::file) else null
        val icon = if (p.kind == PicKind.ICON) PicIcons.of(p.icon) else null
        when {
            file != null -> AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            icon != null -> Icon(icon, null, tint = fg, modifier = Modifier.size(size * 0.54f))
            else -> Text(
                name.trim().take(1).uppercase().ifEmpty { "?" },
                color = fg, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.42f).sp,
            )
        }
    }
}

/**
 * Text with #tags highlighted, links clickable and checklist lines as tick boxes.
 * [onToggle] gets the line number of a tapped tick box.
 */
@Composable
fun RichText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, onToggle: ((Int) -> Unit)? = null) {
    val dims = LocalDims.current
    val primary = MaterialTheme.colorScheme.primary
    val lines = remember(text) { TextTools.lines(text) }
    Column(modifier) {
        val buf = mutableListOf<String>()
        @Composable fun flush() {
            if (buf.isNotEmpty()) {
                val joined = buf.joinToString("\n")
                Text(styled(joined, primary), style = MaterialTheme.typography.bodyLarge, color = color)
                buf.clear()
            }
        }
        lines.forEachIndexed { i, line ->
            when (line) {
                is TextTools.Line.Plain -> buf += line.text
                is TextTools.Line.Check -> {
                    flush()
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .let { m -> if (onToggle != null) m.clickable { onToggle(i) } else m }
                            .padding(vertical = if (dims.compact) 1.dp else 3.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            if (line.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, null,
                            tint = primary, modifier = Modifier.size(if (dims.compact) 18.dp else 20.dp).padding(top = 1.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            styled(line.text, primary),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                textDecoration = if (line.done) TextDecoration.LineThrough else null,
                            ),
                            color = if (line.done) MaterialTheme.colorScheme.onSurfaceVariant else color,
                        )
                    }
                }
            }
        }
        flush()
    }
}

fun styled(text: String, accent: Color, highlight: String? = null, mark: Color = Color.Yellow): AnnotatedString = buildAnnotatedString {
    append(text)
    TextTools.tagRanges(text).forEach { addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium), it.first, it.last + 1) }
    TextTools.urlRanges(text).forEach {
        addLink(
            LinkAnnotation.Url(text.substring(it.first, it.last + 1), TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline))),
            it.first, it.last + 1,
        )
    }
    if (!highlight.isNullOrBlank()) {
        var i = text.indexOf(highlight, ignoreCase = true)
        while (i >= 0) {
            addStyle(SpanStyle(background = mark), i, i + highlight.length)
            i = text.indexOf(highlight, i + highlight.length, ignoreCase = true)
        }
    }
}

/** Photos as a grid, voice notes as players, files and links as chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachmentsView(list: List<Attachment>, modifier: Modifier = Modifier) {
    if (list.isEmpty()) return
    val app = LocalApp.current
    val dims = LocalDims.current
    val images = list.filter { it.kind == AttachmentKind.IMAGE }
    val voices = list.filter { it.kind == AttachmentKind.VOICE }
    val others = list.filter { it.kind == AttachmentKind.FILE || it.kind == AttachmentKind.LINK }
    Column(modifier.padding(top = if (dims.compact) 3.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        voices.forEach { VoiceRow(it) }
        if (images.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                images.forEach { a ->
                    val f = a.file?.let(app.graph.files::file)
                    Box(
                        Modifier.width(if (images.size == 1) dims.thumb * 2.4f else dims.thumb * 1.25f).aspectRatio(1.5f)
                            .clip(RoundedCornerShape(if (dims.compact) 6.dp else 10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable { app.open(a) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.outline)
                        if (f != null) AsyncImage(model = f, contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSizeCompat())
                    }
                }
            }
        }
        if (others.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                others.forEach { a -> AttachmentChip(a, onClick = { app.open(a) }) }
            }
        }
    }
}

private fun Modifier.matchParentSizeCompat() = this.then(Modifier.fillMaxWidth().aspectRatio(1.5f))

fun iconFor(a: Attachment): ImageVector = when (a.kind) {
    AttachmentKind.IMAGE -> Icons.Rounded.Image
    AttachmentKind.LINK -> Icons.Rounded.Link
    AttachmentKind.VOICE -> Icons.Rounded.Mic
    AttachmentKind.FILE -> if (a.mime == "application/pdf") Icons.Rounded.PictureAsPdf else Icons.AutoMirrored.Rounded.InsertDriveFile
}

fun subtitleFor(a: Attachment): String = when (a.kind) {
    AttachmentKind.IMAGE -> "Photo"
    AttachmentKind.LINK -> a.url?.removePrefix("https://")?.removePrefix("http://")?.substringBefore('/') ?: "Link"
    AttachmentKind.VOICE -> Fmt.duration(a.durationMs)
    AttachmentKind.FILE -> Fmt.size(a.size)
}

@Composable
fun AttachmentChip(a: Attachment, onClick: (() -> Unit)? = null, onRemove: (() -> Unit)? = null) {
    val dims = LocalDims.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(if (dims.compact) 6.dp else 10.dp),
        modifier = Modifier.widthIn(max = 300.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        Row(Modifier.padding(start = 8.dp, end = if (onRemove != null) 0.dp else 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(iconFor(a), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(if (dims.compact) 16.dp else 20.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    a.name.ifEmpty { a.url ?: "File" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!dims.compact) Text(subtitleFor(a), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (onRemove != null) {
                androidx.compose.material3.IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Remove", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun VoiceRow(a: Attachment) {
    val app = LocalApp.current
    val state by app.graph.player.state.collectAsState()
    val f = a.file?.let(app.graph.files::file)
    val playing = f != null && state.playing && state.path == f.path
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), modifier = Modifier.widthIn(max = 300.dp)) {
        Row(Modifier.padding(2.dp).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(
                onClick = { if (f != null) app.graph.player.toggle(f) },
                modifier = Modifier.size(if (LocalDims.current.compact) 32.dp else 40.dp),
                colors = IconButtonDefaults.filledIconButtonColors(),
            ) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play voice note") }
            Spacer(Modifier.width(10.dp))
            Waveform(playing, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Text(Fmt.duration(a.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    a.extractedText?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
fun Waveform(active: Boolean, modifier: Modifier = Modifier, bars: Int = 22) {
    var phase by remember { mutableStateOf(0) }
    if (active) LaunchedEffect(Unit) { while (true) { delay(120); phase++ } }
    val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Row(modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(bars) { i ->
            val h = 0.25f + ((i * 37 + 11 + if (active) phase * 7 else 0) % 74) / 100f
            Box(Modifier.weight(1f).height((24 * h).dp).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

enum class SaveState { SAVED_ON_PHONE, BACKED_UP, STALE }

/** The small status chip in the top bar: where the data is safe right now. */
@Composable
fun SaveChip(state: SaveState, onClick: () -> Unit) {
    val ex = LocalExtra.current
    val (icon, label, bg, fg) = when (state) {
        SaveState.BACKED_UP -> listOf(Icons.Rounded.CloudDone, "Backed up", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.primary)
        SaveState.SAVED_ON_PHONE -> listOf(Icons.Rounded.PhoneAndroid, "Saved", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant)
        SaveState.STALE -> listOf(Icons.Rounded.CloudOff, "Not backed up", ex.warnBg, ex.star)
    }
    Surface(onClick = onClick, color = bg as Color, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon as ImageVector, null, tint = fg as Color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label as String, style = MaterialTheme.typography.labelMedium, color = if (state == SaveState.STALE) ex.onWarn else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Asks for a short name, full screen, with the field at the top so nothing moves when the keyboard opens. */
@Composable
fun TextInputDialog(
    title: String,
    initial: String = "",
    label: String = "Name",
    confirm: String = "Save",
    singleLine: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    FormScreen(title, confirm, value.text.isNotBlank(), onDismiss, onConfirm = { if (value.text.isNotBlank()) onConfirm(value.text.trim()) }) {
        OutlinedTextField(value, { value = it }, label = { Text(label) }, singleLine = singleLine, modifier = Modifier.fillMaxWidth().focusRequester(focus))
    }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = if (LocalDims.current.compact) 8.dp else 16.dp, bottom = 4.dp),
    )
}

@Composable
fun CountBadge(n: Int) {
    Box(
        Modifier.clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 7.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) { Text("$n", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** A card in comfortable mode; a plain row with a divider line in compact mode. */
@Composable
fun VaraCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dims = LocalDims.current
    if (dims.compact) {
        Column(modifier.fillMaxWidth()) {
            Box(Modifier.padding(horizontal = 2.dp, vertical = dims.cardPad)) { content() }
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(dims.cardRadius),
            modifier = modifier.fillMaxWidth().padding(bottom = dims.gap),
        ) { Box(Modifier.padding(dims.cardPad)) { content() } }
    }
}

@Composable
fun EmptyState(icon: ImageVector, text: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(6.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

@Suppress("unused")
private fun Modifier.dashed(color: Color) = border(1.dp, color, RoundedCornerShape(12.dp))

@Composable
fun rememberContext() = LocalContext.current
