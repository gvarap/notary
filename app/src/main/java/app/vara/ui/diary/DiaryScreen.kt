package app.vara.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.vara.core.model.Entry
import app.vara.core.store.DayMark
import app.vara.core.text.TextTools
import app.vara.core.time.DayRange
import app.vara.core.time.Periods
import app.vara.ui.DiaryMode
import app.vara.ui.LocalApp
import app.vara.ui.rememberQuery
import app.vara.ui.common.AttachmentsView
import app.vara.ui.common.EmptyState
import app.vara.ui.common.Fmt
import app.vara.ui.common.RichText
import app.vara.ui.common.VaraCard
import app.vara.ui.theme.LocalDims
import app.vara.ui.theme.LocalExtra
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

@Composable
fun DiaryScreen(header: @Composable () -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    var editing by remember { mutableStateOf<EntryDraft?>(null) }
    var summary by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    LaunchedEffect(app.pendingNewEntry) {
        if (app.pendingNewEntry) {
            app.pendingNewEntry = false
            editing = EntryDraft(day = LocalDate.now())
        }
    }

    val openSummary: (String, String) -> Unit = { key, title ->
        app.graph.scope.launch {
            val cur = app.graph.store.summary(key) ?: ""
            summary = Triple(key, title, cur)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = dims.screenPad, end = dims.screenPad, bottom = 96.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { header() }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = if (dims.compact) 2.dp else 6.dp)) {
                    DiaryMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = app.diaryMode == m,
                            onClick = { app.diaryMode = m },
                            shape = SegmentedButtonDefaults.itemShape(i, DiaryMode.entries.size),
                            icon = {},
                        ) { Text(m.label, maxLines = 1) }
                    }
                }
            }
            when (app.diaryMode) {
                DiaryMode.DAY -> dayView(this, app.diaryDay, onEdit = { editing = it.toDraft() }, onNew = { editing = EntryDraft(day = app.diaryDay.coerceAtMost(LocalDate.now())) })
                DiaryMode.WEEK -> weekView(this, openSummary)
                DiaryMode.MONTH -> monthView(this, openSummary)
                DiaryMode.QUARTER -> quarterView(this, openSummary)
            }
        }
        ExtendedFloatingActionButton(
            onClick = { editing = EntryDraft(day = if (app.diaryMode == DiaryMode.DAY) app.diaryDay.coerceAtMost(LocalDate.now()) else LocalDate.now()) },
            icon = { Icon(Icons.Rounded.Edit, null) },
            text = { Text("New entry") },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    editing?.let { EntryEditorSheet(it, onDismiss = { editing = null }) }
    summary?.let { (k, t, s) -> SummarySheet(k, t, s, onDismiss = { summary = null }) }
}

private fun LocalDate.coerceAtMost(max: LocalDate) = if (isAfter(max)) max else this

private fun Entry.toDraft() = EntryDraft(id, day, text, starred, attachments, createdAt)

// ---------------------------------------------------------------- day

private fun dayView(scope: androidx.compose.foundation.lazy.LazyListScope, day: LocalDate, onEdit: (Entry) -> Unit, onNew: () -> Unit) {
    scope.item(key = "strip") { WeekStrip(day) }
    scope.item(key = "dayhead") {
        val today = LocalDate.now()
        Row(Modifier.padding(horizontal = 2.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
            Text(Fmt.longDay(day), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            if (day == today) {
                Spacer(Modifier.width(10.dp))
                Text("Today", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    scope.item(key = "otd") { OnThisDay(day) }
    scope.item(key = "entries") { DayEntries(day, onEdit, onNew) }
}

@Composable
private fun DayEntries(day: LocalDate, onEdit: (Entry) -> Unit, onNew: () -> Unit) {
    val entries = rememberQuery(day) { entriesForDay(day) } ?: return
    if (entries.isEmpty()) {
        EmptyState(Icons.AutoMirrored.Rounded.MenuBook, "Nothing written on this day.") {
            FilledTonalButton(onClick = onNew) { Icon(Icons.Rounded.Edit, null); Spacer(Modifier.width(8.dp)); Text("Write an entry") }
        }
    } else {
        Column { entries.forEach { EntryCard(it, onEdit) } }
    }
}

@Composable
fun EntryCard(e: Entry, onEdit: (Entry) -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    VaraCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Fmt.time(app.context, e.createdAt) + if (e.edited) " · edited" else "",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onEdit(e) }, modifier = Modifier.size(dims.iconButton)) {
                    Icon(Icons.Rounded.Edit, "Edit or delete entry", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { app.act { setEntryStarred(e.id, !e.starred) } }, modifier = Modifier.size(dims.iconButton)) {
                    Icon(
                        if (e.starred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        if (e.starred) "Important, tap to unmark" else "Mark as important",
                        tint = if (e.starred) LocalExtra.current.star else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (e.text.isNotBlank()) RichText(e.text, onToggle = { line -> app.act { toggleEntryCheck(e.id, line) } })
            AttachmentsView(e.attachments)
        }
    }
}

@Composable
private fun WeekStrip(day: LocalDate) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val week = Periods.week(day)
    val marks = rememberQuery(week) { dayMarks(week) } ?: emptyMap()
    val today = LocalDate.now()
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { app.diaryDay = day.minusWeeks(1) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.ChevronLeft, "Previous week") }
        Row(Modifier.weight(1f)) {
            week.days.forEach { d ->
                val m = marks[d]
                val sel = d == day
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { app.diaryDay = d }.padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(Fmt.dow(d, TextStyle.NARROW), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val size = if (dims.compact) 26.dp else 32.dp
                    Box(
                        Modifier.size(size).clip(CircleShape)
                            .background(if (sel) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                            .let { if (d == today && !sel) it.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else it },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${d.dayOfMonth}", fontWeight = FontWeight.Medium,
                            color = when { sel -> MaterialTheme.colorScheme.onPrimary; d == today -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurface },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Dot(m)
                }
            }
        }
        IconButton(onClick = { app.diaryDay = day.plusWeeks(1) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.ChevronRight, "Next week") }
    }
}

@Composable
private fun Dot(m: DayMark?) {
    val color = when {
        m == null -> androidx.compose.ui.graphics.Color.Transparent
        m.starred -> LocalExtra.current.star
        else -> MaterialTheme.colorScheme.primary
    }
    Box(Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape).background(color))
}

@Composable
private fun OnThisDay(day: LocalDate) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val items = rememberQuery(day) { onThisDay(day) } ?: return
    if (items.isEmpty()) return
    val settings by app.graph.settings.flow.collectAsStateCompat()
    val open = settings?.onThisDayOpen ?: true
    Surface(
        color = if (dims.compact) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(dims.cardRadius),
        modifier = Modifier.fillMaxWidth().padding(bottom = dims.gap),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { app.graph.scope.launch { app.graph.settings.setOnThisDayOpen(!open) } }
                    .padding(horizontal = 12.dp, vertical = if (dims.compact) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("On this day", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text("${items.size} ${if (items.size == 1) "memory" else "memories"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Rounded.ExpandMore, if (open) "Hide" else "Show", modifier = Modifier.rotate(if (open) 0f else -90f))
            }
            if (open) {
                items.forEach { (lb, e) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { app.openDay(e.day) }.padding(horizontal = 12.dp, vertical = if (dims.compact) 3.dp else 6.dp),
                    ) {
                        Text(lb.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(92.dp).padding(top = 2.dp))
                        Text(
                            TextTools.preview(e.text).ifEmpty { if (e.attachments.isNotEmpty()) "Attachment" else "" },
                            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.Flow<T>.collectAsStateCompat() =
    androidx.compose.runtime.produceState<T?>(null, this) { collect { value = it } }

// ---------------------------------------------------------------- summaries

@Composable
private fun SummaryBlock(key: String, kind: String, title: String, onEdit: (String, String) -> Unit) {
    val dims = LocalDims.current
    val text = rememberQuery(key) { summary(key) }
    if (text != null) {
        Row(
            Modifier.fillMaxWidth().padding(top = if (dims.compact) 4.dp else 8.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface).clickable { onEdit(key, title) }.padding(horizontal = 10.dp, vertical = if (dims.compact) 5.dp else 8.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.Edit, "Edit $kind summary", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    } else {
        TextButton(onClick = { onEdit(key, title) }, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Rounded.EditNote, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add a $kind summary")
        }
    }
}

@Composable
private fun ImportantList(range: DayRange) {
    val app = LocalApp.current
    val starred = rememberQuery(range) { starredInRange(range) } ?: return
    if (starred.isEmpty()) return
    Text("Important", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    starred.forEach { e ->
        Row(Modifier.fillMaxWidth().clickable { app.openDay(e.day) }.padding(vertical = 5.dp)) {
            Icon(Icons.Rounded.Star, null, tint = LocalExtra.current.star, modifier = Modifier.size(18.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(TextTools.preview(e.text).ifEmpty { "Attachment" }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(Fmt.shortDay(e.day), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Stats(range: DayRange) {
    val s = rememberQuery(range) { rangeStats(range) } ?: return
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        listOf(s.entries to "entries", s.daysWritten to "days written", s.starred to "important", s.photos to "photos").forEach { (n, l) ->
            Column {
                Text("$n", style = MaterialTheme.typography.titleLarge)
                Text(l, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------------------------------------------------------- week

private fun weekView(scope: androidx.compose.foundation.lazy.LazyListScope, onEdit: (String, String) -> Unit) {
    scope.item(key = "weeks") { Weeks(onEdit) }
}

@Composable
private fun Weeks(onEdit: (String, String) -> Unit) {
    var count by remember { mutableIntStateOf(8) }
    val thisWeek = Periods.weekStart(LocalDate.now())
    Column {
        (0 until count).forEach { i -> WeekCard(thisWeek.minusWeeks(i.toLong()), onEdit) }
        TextButton(onClick = { count += 8 }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Show older weeks") }
    }
}

@Composable
private fun WeekCard(start: LocalDate, onEdit: (String, String) -> Unit) {
    val app = LocalApp.current
    val range = Periods.week(start)
    val marks = rememberQuery(range) { dayMarks(range) } ?: emptyMap()
    val thisWeek = Periods.weekStart(LocalDate.now())
    val label = when (start) {
        thisWeek -> "This week"
        thisWeek.minusWeeks(1) -> "Last week"
        else -> "Week ${Periods.isoWeekNumber(start)}"
    }
    val end = range.end
    val span = if (start.month == end.month) "${start.dayOfMonth} to ${end.dayOfMonth} ${Fmt.month(end.monthValue, TextStyle.SHORT)}"
    else "${Fmt.shortDay(start)} to ${Fmt.shortDay(end)}"
    val total = marks.values.sumOf { it.count }
    VaraCard {
        Column {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("$span · $total entries", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().height(if (LocalDims.current.compact) 40.dp else 56.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                range.days.forEach { d ->
                    val n = marks[d]?.count ?: 0
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clickable { app.openDay(d) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(
                            Modifier.fillMaxWidth(0.8f).fillMaxHeight(if (n == 0) 0.06f else minOf(1f, 0.25f + n * 0.2f) * 0.7f)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (n == 0) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary),
                        )
                        Text(Fmt.dow(d, TextStyle.NARROW), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            SummaryBlock(Periods.weekKey(start), "weekly", "Weekly summary", onEdit)
            ImportantList(range)
        }
    }
}

// ---------------------------------------------------------------- month

private fun monthView(scope: androidx.compose.foundation.lazy.LazyListScope, onEdit: (String, String) -> Unit) {
    scope.item(key = "month") { Month(onEdit) }
}

@Composable
private fun Month(onEdit: (String, String) -> Unit) {
    val app = LocalApp.current
    val dims = LocalDims.current
    val ym = YearMonth.from(app.diaryDay)
    val range = Periods.month(ym)
    val marks = rememberQuery(range) { dayMarks(range) } ?: emptyMap()
    val today = LocalDate.now()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.diaryDay = ym.minusMonths(1).atDay(1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous month") }
            Text("${Fmt.month(ym.monthValue)} ${ym.year}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { app.diaryDay = ym.plusMonths(1).atDay(1) }) { Icon(Icons.Rounded.ChevronRight, "Next month") }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val lead = ym.atDay(1).dayOfWeek.value - 1
        val cells = List(lead) { null } + range.days
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { d ->
                    if (d == null) Spacer(Modifier.weight(1f)) else {
                        Column(
                            Modifier.weight(1f).height(if (dims.compact) 36.dp else 46.dp).clip(RoundedCornerShape(12.dp)).clickable { app.openDay(d) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                "${d.dayOfMonth}",
                                color = if (d == today) MaterialTheme.colorScheme.primary else if (d.isAfter(today)) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Dot(marks[d])
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        VaraCard {
            Column {
                Text("${Fmt.month(ym.monthValue)} in short", style = MaterialTheme.typography.titleMedium)
                Stats(range)
                SummaryBlock(Periods.monthKey(ym), "monthly", "Monthly summary", onEdit)
                ImportantList(range)
            }
        }
    }
}

// ---------------------------------------------------------------- quarter

private fun quarterView(scope: androidx.compose.foundation.lazy.LazyListScope, onEdit: (String, String) -> Unit) {
    scope.item(key = "quarter") { Quarter(onEdit) }
}

@Composable
private fun Quarter(onEdit: (String, String) -> Unit) {
    val app = LocalApp.current
    val year = app.diaryDay.year
    val q = Periods.quarterOf(app.diaryDay)
    val range = Periods.quarter(year, q)
    val months = Periods.quarterMonths(year, q)
    val monthSums = rememberQuery(year, q) { summaries(months.map { Periods.monthKey(it) }) } ?: emptyMap()
    val monthCounts = rememberQuery(year, q) { dayMarks(range) } ?: emptyMap()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.diaryDay = app.diaryDay.minusYears(1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous year") }
            Text("$year", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { app.diaryDay = app.diaryDay.plusYears(1) }) { Icon(Icons.Rounded.ChevronRight, "Next year") }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { n ->
                val first = Periods.quarterMonths(year, n)
                val on = n == q
                Surface(
                    onClick = { app.diaryDay = first[0].atDay(1) },
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Q$n", fontWeight = FontWeight.Medium)
                        Text("${Fmt.month(first[0].monthValue, TextStyle.SHORT)} to ${Fmt.month(first[2].monthValue, TextStyle.SHORT)}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        VaraCard {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("Q$q $year", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("${Fmt.month(months[0].monthValue)} to ${Fmt.month(months[2].monthValue)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Stats(range)
                SummaryBlock(Periods.quarterKey(year, q), "quarterly", "Quarterly summary", onEdit)
                ImportantList(range)
                months.forEach { m ->
                    val n = monthCounts.filterKeys { YearMonth.from(it) == m }.values.sumOf { it.count }
                    Column(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clickable { onEdit(Periods.monthKey(m), "Monthly summary") },
                    ) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        Row(Modifier.padding(top = 8.dp)) {
                            Text(Fmt.month(m.monthValue), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text("$n entries", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            monthSums[Periods.monthKey(m)] ?: "No monthly summary yet. Tap to add one.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
