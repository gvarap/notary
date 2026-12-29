package app.vara.ui.common

import android.view.WindowManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.isSpecified

/**
 * Shows [content] as a full screen above everything, in one step and without animation.
 * The window never moves or resizes when the keyboard opens: content at the top stays put,
 * and only parts that ask for the keyboard's space (the toolbar) sit above it.
 * Back calls [onDismissRequest], so editors can ask before dropping unsaved changes.
 */
@Composable
fun FullScreenDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val surface = MaterialTheme.colorScheme.surface
        SideEffect {
            window?.let {
                it.setWindowAnimations(0)
                @Suppress("DEPRECATION")
                it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                WindowCompat.setDecorFitsSystemWindows(it, false)
                it.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                // No dark shade behind the editor, so the bars at the top and bottom of the screen
                // show the app's own colour instead of black strips.
                it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                it.setDimAmount(0f)
                it.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(surface.toArgb()))
                it.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                it.statusBarColor = surface.toArgb()
                @Suppress("DEPRECATION")
                it.navigationBarColor = surface.toArgb()
                val light = androidx.core.graphics.ColorUtils.calculateLuminance(surface.toArgb()) > 0.5
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
    }
}

/** True while an editor has little height left, as in landscape with the keyboard open. */
val LocalShortEditor = androidx.compose.runtime.compositionLocalOf { false }

/**
 * The bar at the top of every editor and form: close, the title, an optional menu, and the
 * main button. The button keeps its full width; the title gives way and shortens instead.
 */
@Composable
fun EditorTopBar(
    title: String,
    subtitle: String? = null,
    onClose: () -> Unit,
    confirmLabel: String = "Save",
    confirmEnabled: Boolean = true,
    onConfirm: () -> Unit,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.testTag("editor-close")) { Icon(Icons.Rounded.Close, "Close") }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null && !LocalShortEditor.current) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (menu != null) {
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
                DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) { menu { menuOpen = false } }
            }
        }
        Button(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.testTag("editor-confirm")) {
            Text(confirmLabel, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Layout for writing: top bar, an optional line of details, the writing area filling the
 * space, attachments that wrap onto new lines, and a toolbar that sits right above the keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorLayout(
    topBar: @Composable () -> Unit,
    details: (@Composable RowScope.() -> Unit)? = null,
    attachments: (@Composable () -> Unit)? = null,
    toolbar: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Space left above the keyboard. In landscape with the keyboard open it is small, so the
        // details scroll with the text and the toolbar steps aside, leaving room to see the writing.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val keyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
        val free = maxHeight - keyboard
        val short = free < 360.dp
        val showToolbar = toolbar != null && (free >= 260.dp || keyboard < 1.dp)
        val keyboardOpen = keyboard >= 1.dp
        Column(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(LocalShortEditor provides (short && keyboardOpen)) { topBar() }
            val detailsRow: @Composable () -> Unit = {
                if (details != null) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        content = details,
                    )
                }
            }
            if (!short) detailsRow()
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                // With the keyboard open and little room, the details wait until it closes.
                if (short && !keyboardOpen) detailsRow()
                Column(Modifier.padding(horizontal = 16.dp)) {
                    body()
                    if (attachments != null) attachments()
                    Spacer(Modifier.size(8.dp))
                }
            }
            if (showToolbar) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = toolbar!!,
                )
            } else {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)))
            }
        }
    }
}

/** A short form (a name, a link, a password) as a full screen with its fields at the top. */
@Composable
fun FormScreen(
    title: String,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize()) {
            EditorTopBar(title, onClose = onDismiss, confirmLabel = confirmLabel, confirmEnabled = confirmEnabled, onConfirm = onConfirm)
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

/** Attachment chips that wrap onto new lines instead of running off the screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrappingChips(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 8.dp).testTag("attachments"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/**
 * One line of text that shrinks to fit instead of wrapping or cutting off, for labels in
 * tight places such as segmented buttons and screen titles with large text sizes.
 */
@Composable
fun FitText(text: String, style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current, modifier: Modifier = Modifier) {
    val color = androidx.compose.material3.LocalContentColor.current
    androidx.compose.foundation.text.BasicText(
        text, modifier,
        style = style.merge(androidx.compose.ui.text.TextStyle(color = if (style.color.isSpecified) style.color else color)),
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = androidx.compose.ui.unit.TextUnit(5f, androidx.compose.ui.unit.TextUnitType.Sp), maxFontSize = style.fontSize.takeIf { it.isSpecified } ?: androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)),
    )
}
