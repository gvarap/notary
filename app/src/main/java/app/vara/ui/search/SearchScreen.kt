package app.vara.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vara.core.model.Attachment
import app.vara.core.store.SearchFilter
import app.vara.core.text.TextTools
import app.vara.core.time.Periods
import app.vara.ui.DiaryMode
import app.vara.ui.LocalApp
import app.vara.ui.Screen
import app.vara.ui.rememberQuery
import app.vara.ui.common.Avatar
import app.vara.ui.common.EmptyState
import app.vara.ui.common.Fmt
import app.vara.ui.common.SectionLabel
import app.vara.ui.common.styled
import app.vara.ui.theme.LocalDims
import app.vara.ui.theme.LocalExtra
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val dims = LocalDims.current
    var input by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(input) { delay(200); query = input }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val results = rememberQuery(query, filter) { search(query, filter) }
    val tags = rememberQuery { tagCounts() } ?: emptyList()
    val mark = LocalExtra.current.mark
    val accent = MaterialTheme.colorScheme.primary
    val q = query.trim().takeUnless { it.startsWith("#") }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = input, onValueChange = { input = it },
            placeholder = { Text("Search diary and notes") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (input.isNotEmpty()) IconButton(onClick = { input = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).focusRequester(focus),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchFilter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = dims.screenPad, vertical = 4.dp), modifier = Modifier.weight(1f).imePadding()) {
            if (query.isBlank() && filter == SearchFilter.ALL) {
                if (tags.isNotEmpty()) {
                    item { SectionLabel("Your tags") }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            tags.forEach { t -> AssistChip(onClick = { input = "#${t.tag}" }, label = { Text("#${t.tag} · ${t.count}") }) }
                        }
                    }
                }
                item {
                    SectionLabel("Search looks through")
                    Text(
                        "Diary entries, summaries, notes, channel and topic names, #tags, file names, links, and the text inside photos and PDFs.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                return@LazyColumn
            }
            val r = results ?: return@LazyColumn
            if (r.isEmpty) {
                item { EmptyState(Icons.Rounded.Search, if (query.isBlank()) "Nothing here yet." else "Nothing found for \u201c${query.trim()}\u201d.") }
                return@LazyColumn
            }
            if (r.summaries.isNotEmpty()) {
                item { SectionLabel("Summaries · ${r.summaries.size}") }
                items(r.summaries, key = { "s" + it.first }) { (key, text) ->
                    ResultRow(
                        icon = { Icon(Icons.Rounded.CalendarMonth, null, tint = accent) },
                        title = summaryLabel(key), body = { Text(styled(text, accent, q, mark), maxLines = 3, overflow = TextOverflow.Ellipsis) },
                    ) {
                        val range = Periods.rangeOfKey(key) ?: return@ResultRow
                        app.diaryDay = range.start
                        app.diaryMode = when (key.first()) { 'w' -> DiaryMode.WEEK; 'm' -> DiaryMode.MONTH; else -> DiaryMode.QUARTER }
                        app.tab(Screen.Diary)
                        app.diaryDay = range.start
                    }
                }
            }
            if (r.entries.isNotEmpty()) {
                item { SectionLabel("Diary · ${r.entries.size}") }
                items(r.entries, key = { "e" + it.id }) { e ->
                    ResultRow(
                        icon = { Icon(if (e.starred) Icons.Rounded.Star else Icons.AutoMirrored.Rounded.MenuBook, null, tint = if (e.starred) LocalExtra.current.star else accent) },
                        title = Fmt.relDay(e.day) + " · " + Fmt.time(app.context, e.createdAt),
                        body = {
                            Text(styled(TextTools.preview(e.text, 400), accent, q, mark), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            InsideFiles(e.attachments, q)
                        },
                    ) { app.openDay(e.day) }
                }
            }
            if (r.notes.isNotEmpty()) {
                item { SectionLabel("Notes · ${r.notes.size}") }
                items(r.notes, key = { "n" + it.note.id }) { h ->
                    ResultRow(
                        icon = {
                            Icon(Icons.Rounded.Description, null, tint = accent)
                        },
                        title = "${h.channelName} › ${h.topicName} · " + if (filter == SearchFilter.REMINDERS && h.note.remindAt != null) "Reminder " + Fmt.whenFull(app.context, h.note.remindAt!!) else Fmt.relDay(Fmt.day(h.note.createdAt)),
                        body = {
                            Text(styled(TextTools.preview(h.note.text, 400).ifEmpty { "Attachment" }, accent, q, mark), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            InsideFiles(h.note.attachments, q)
                        },
                    ) { app.openTopic(h.note.topicId, h.note.id) }
                }
            }
            item { Spacer(Modifier.size(24.dp)) }
        }
    }
}

@Composable
private fun InsideFiles(atts: List<Attachment>, q: String?) {
    if (q.isNullOrBlank()) return
    val mark = LocalExtra.current.mark
    val accent = MaterialTheme.colorScheme.primary
    val hit = atts.firstOrNull { it.extractedText?.contains(q, ignoreCase = true) == true } ?: return
    val t = hit.extractedText!!.replace(Regex("\\s+"), " ")
    val i = t.indexOf(q, ignoreCase = true).coerceAtLeast(0)
    val snippet = "…" + t.substring(maxOf(0, i - 30), minOf(t.length, i + q.length + 40)) + "…"
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Description, null, Modifier.size(14.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(
            styled("Inside ${hit.name}: $snippet", accent, q, mark),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ResultRow(icon: @Composable () -> Unit, title: String, body: @Composable () -> Unit, onClick: () -> Unit) {
    val dims = LocalDims.current
    Surface(
        onClick = onClick,
        color = if (dims.compact) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(if (dims.compact) 6.dp else 12.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = if (dims.compact) 2.dp else 6.dp),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = if (dims.compact) 4.dp else 8.dp)) {
            Column(Modifier.padding(top = 2.dp)) { icon() }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                body()
            }
        }
    }
}

private fun summaryLabel(key: String): String = when (key.first()) {
    'w' -> "Week of " + Fmt.shortDay(LocalDate.parse(key.substring(1)))
    'm' -> YearMonth.parse(key.substring(1)).let { "${Fmt.month(it.monthValue)} ${it.year} summary" }
    else -> key.substring(1).split('-').let { (y, q) -> "Q$q $y summary" }
}

