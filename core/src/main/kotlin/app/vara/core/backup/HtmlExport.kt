package app.vara.core.backup

import app.vara.core.model.Attachment
import app.vara.core.model.AttachmentKind
import app.vara.core.model.Entry
import app.vara.core.model.Note
import app.vara.core.store.VaraStore
import app.vara.core.text.TextTools
import app.vara.core.time.Periods
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Base64
import java.util.Locale

/**
 * Writes the whole diary and all notes as one web page that opens in any browser, with
 * photos inside it, for reading outside the app. It is read-only and can't be restored from:
 * the .notary backup stays the way to bring data back.
 *
 * The page is written straight to [out] as it goes, so many photos don't fill the memory.
 * Every piece of user text is escaped, so nothing typed can run as code in the page.
 */
class HtmlExport(
    private val store: VaraStore,
    private val filesDir: File,
    private val appVersion: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
) {
    data class Result(val entries: Int, val notes: Int, val summaries: Int, val photos: Int)

    private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    private val timeFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    private val stampFmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)

    fun write(out: OutputStream, now: Long = System.currentTimeMillis()): Result {
        val o = BufferedOutputStream(out, 64 * 1024)
        fun w(s: String) = o.write(s.toByteArray(Charsets.UTF_8))
        var photos = 0

        val entries = store.allEntries()
        val summaries = store.allSummaries()
        val groups = store.groups().associateBy { it.id }
        val channels = store.channels()

        fun attachments(list: List<Attachment>) {
            if (list.isEmpty()) return
            w("<div class=\"att\">")
            for (a in list) {
                when (a.kind) {
                    AttachmentKind.IMAGE -> {
                        val f = a.file?.let { BackupManager.safeChild(filesDir, it) }
                        val mime = imageMime(a)
                        if (f != null && f.isFile && mime != null) {
                            w("<img loading=\"lazy\" alt=\"${esc(a.name.ifBlank { "Photo" })}\" src=\"data:$mime;base64,")
                            o.flush()
                            // Streamed in pieces, so a large photo never sits in memory as text.
                            val enc = Base64.getEncoder().wrap(NonClosing(o))
                            f.inputStream().use { it.copyTo(enc, 32 * 1024) }
                            enc.close()
                            w("\">")
                            photos++
                        } else {
                            w("<div class=\"file\">Photo: ${esc(a.name.ifBlank { "photo" })} (not included)</div>")
                        }
                        a.extractedText?.takeIf { it.isNotBlank() }?.let { found("Text in this photo", it) .let(::w) }
                    }
                    AttachmentKind.VOICE -> {
                        w("<div class=\"file\">Voice note, ${duration(a.durationMs)}. The sound is in the .notary backup.</div>")
                        a.extractedText?.takeIf { it.isNotBlank() }?.let { w(found("What was said", it)) }
                    }
                    AttachmentKind.LINK -> {
                        val url = a.url.orEmpty()
                        val label = esc(a.name.ifBlank { url })
                        if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                            w("<div class=\"file\">Link: <a href=\"${esc(url)}\" rel=\"noopener noreferrer\">$label</a></div>")
                        } else {
                            w("<div class=\"file\">Link: $label ${esc(url)}</div>")
                        }
                    }
                    AttachmentKind.FILE -> {
                        w("<div class=\"file\">File: ${esc(a.name.ifBlank { "file" })}, ${size(a.size)}. The file itself is in the .notary backup.</div>")
                        a.extractedText?.takeIf { it.isNotBlank() }?.let { w(found("Text in this file", it)) }
                    }
                }
            }
            w("</div>")
        }

        w(HEAD)
        w("<header><h1>Notary</h1><p class=\"meta\">Exported ${esc(stamp(now))} from Notary $appVersion. " +
            "${count(entries.size, "diary entry", "diary entries")}, ${count(summaries.size, "summary", "summaries")}, ${count(channels.size, "channel", "channels")}. " +
            "This page is for reading only; to bring data back into Notary, use a .notary backup.</p>")
        w("<nav><a href=\"#diary\">Diary</a>")
        if (summaries.isNotEmpty()) w(" · <a href=\"#summaries\">Summaries</a>")
        if (channels.isNotEmpty()) w(" · <a href=\"#notes\">Notes</a>")
        w("</nav></header><main>")

        // Diary, newest month first, each day oldest entry first, as in the app.
        w("<section id=\"diary\"><h2>Diary</h2>")
        if (entries.isEmpty()) w("<p class=\"meta\">No diary entries.</p>")
        val byMonth = entries.groupBy { it.day.withDayOfMonth(1) }.toSortedMap(compareByDescending { it })
        if (byMonth.size > 1) {
            w("<p class=\"toc\">")
            w(byMonth.keys.joinToString(" · ") { "<a href=\"#m${it}\">${esc(monthFmt.format(it))}</a>" })
            w("</p>")
        }
        for ((month, list) in byMonth) {
            w("<h3 id=\"m$month\">${esc(monthFmt.format(month))}</h3>")
            for ((day, dayEntries) in list.groupBy { it.day }.toSortedMap(compareByDescending { it })) {
                w("<h4>${esc(dayFmt.format(day))}</h4>")
                for (e in dayEntries) {
                    w("<article class=\"item\"><div class=\"meta\">${esc(time(e.createdAt))}")
                    if (e.edited) w(" · edited")
                    if (e.starred) w(" · <span class=\"star\">★ important</span>")
                    w("</div>")
                    w(body(e.text))
                    attachments(e.attachments)
                    w("</article>")
                }
            }
            o.flush()
        }
        w("</section>")

        if (summaries.isNotEmpty()) {
            w("<section id=\"summaries\"><h2>Summaries</h2>")
            for ((key, text) in summaries.sortedByDescending { Periods.rangeOfKey(it.first)?.start ?: LocalDate.MIN }) {
                w("<article class=\"item\"><div class=\"meta\">${esc(summaryTitle(key))}</div>${body(text)}</article>")
            }
            w("</section>")
        }

        // Notes: each channel, its topics in order, each topic's notes oldest first like a chat.
        var noteCount = 0
        if (channels.isNotEmpty()) {
            w("<section id=\"notes\"><h2>Notes</h2><p class=\"toc\">")
            w(channels.joinToString(" · ") { "<a href=\"#c${it.id}\">${esc(it.name)}</a>" })
            w("</p>")
            for (c in channels) {
                val group = c.groupId?.let { groups[it]?.name }
                w("<h3 id=\"c${c.id}\">${esc(c.name)}")
                if (group != null) w(" <span class=\"meta\">in ${esc(group)}</span>")
                if (c.pinned) w(" <span class=\"meta\">· pinned</span>")
                w("</h3>")
                for (t in store.topics(c.id)) {
                    val notes = store.notes(t.id).sortedBy { it.createdAt }
                    if (notes.isEmpty()) continue
                    w("<h4>${esc(t.name)} <span class=\"meta\">· ${notes.size} ${if (notes.size == 1) "note" else "notes"}</span></h4>")
                    for (n in notes) {
                        note(n, ::w)
                        attachments(n.attachments)
                        w("</article>")
                        noteCount++
                    }
                    o.flush()
                }
            }
            w("</section>")
        }
        w("</main></body></html>\n")
        o.flush()
        return Result(entries.size, noteCount, summaries.size, photos)
    }

    private fun note(n: Note, w: (String) -> Unit) {
        w("<article class=\"item\"><div class=\"meta\">${esc(stamp(n.createdAt))}")
        if (n.edited) w(" · edited")
        if (n.pinned) w(" · pinned")
        n.remindAt?.let { w(" · reminder ${esc(stamp(it))}") }
        w("</div>")
        w(body(n.text))
    }

    /** Text with line breaks kept, checklists as ticked or empty boxes and #tags highlighted. */
    private fun body(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder("<div class=\"text\">")
        for (line in TextTools.lines(text)) {
            when (line) {
                is TextTools.Line.Plain -> sb.append(tags(esc(line.text))).append("<br>")
                is TextTools.Line.Check -> sb.append("<span class=\"check")
                    .append(if (line.done) " done\">☑ " else "\">☐ ")
                    .append(tags(esc(line.text))).append("</span><br>")
            }
        }
        return sb.append("</div>").toString()
    }

    private fun found(title: String, text: String) =
        "<details><summary>${esc(title)}</summary><div class=\"text\">${esc(text).replace("\n", "<br>")}</div></details>"

    private fun summaryTitle(key: String): String {
        val r = Periods.rangeOfKey(key) ?: return key
        return when (key.first()) {
            'w' -> "Week of ${dayFmt.format(r.start)}"
            'm' -> "Month: ${monthFmt.format(r.start)}"
            else -> "Quarter ${key.substringAfter('-')} of ${r.start.year}"
        }
    }

    private fun time(ms: Long) = timeFmt.format(Instant.ofEpochMilli(ms).atZone(zone))
    private fun stamp(ms: Long) = stampFmt.format(Instant.ofEpochMilli(ms).atZone(zone))

    companion object {
        /** Escapes text for use inside HTML elements and quoted attributes. */
        fun esc(s: String): String {
            val sb = StringBuilder(s.length + 16)
            for (ch in s) when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
            return sb.toString()
        }

        private val tagInEscaped = Regex("""(?<=^|\s)#([\p{L}\p{N}_][\p{L}\p{M}\p{N}_-]*)""")
        private fun tags(escaped: String) = tagInEscaped.replace(escaped) { "<span class=\"tag\">${it.value}</span>" }

        /** Only picture types a browser can show are embedded. */
        fun imageMime(a: Attachment): String? {
            val m = a.mime?.lowercase()
            if (m != null && m in SHOWABLE) return m
            val ext = (a.file ?: a.name).substringAfterLast('.', "").lowercase()
            return when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "avif" -> "image/avif"
                else -> null
            }
        }

        private val SHOWABLE = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")

        private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

        private fun duration(ms: Long): String {
            val s = ms / 1000
            return "%d:%02d".format(s / 60, s % 60)
        }

        private fun size(bytes: Long): String = when {
            bytes >= 1_000_000 -> "%.1f MB".format(Locale.ROOT, bytes / 1_000_000.0)
            bytes >= 1_000 -> "${bytes / 1_000} KB"
            else -> "$bytes bytes"
        }

        private const val HEAD = """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
<title>Notary</title>
<style>
:root{color-scheme:light dark;--bg:#fbf8ff;--card:#f0edf6;--fg:#1b1b21;--muted:#5d5e6a;--accent:#3d5a9a;--star:#a86a00}
@media (prefers-color-scheme:dark){:root{--bg:#121318;--card:#1f2026;--fg:#e4e1e9;--muted:#a9a8b4;--accent:#aec6ff;--star:#ffb74d}}
body{margin:0;background:var(--bg);color:var(--fg);font:16px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
header,main{max-width:760px;margin:0 auto;padding:16px}
h1{margin:8px 0 0}h2{margin:32px 0 8px;border-bottom:1px solid var(--card);padding-bottom:4px}
h3{margin:24px 0 8px;color:var(--accent)}h4{margin:18px 0 6px}
a{color:var(--accent)}nav{margin-top:8px;font-weight:600}
.meta{color:var(--muted);font-size:13px;font-weight:normal}.toc{font-size:14px;line-height:1.8}
.item{background:var(--card);border-radius:12px;padding:10px 14px;margin:8px 0;overflow-wrap:anywhere}
.text{margin-top:4px}.tag{color:var(--accent);font-weight:600}.star{color:var(--star)}
.check.done{text-decoration:line-through;color:var(--muted)}
.att img{display:block;max-width:100%;height:auto;border-radius:8px;margin-top:8px}
.file{margin-top:6px;font-size:14px;color:var(--muted)}
details{margin-top:4px;font-size:14px}summary{cursor:pointer;color:var(--muted)}
@media print{.item{break-inside:avoid}}
</style></head><body>
"""
    }
}

/** Lets the Base64 stream finish without closing the page's stream. */
private class NonClosing(private val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() = out.flush()
}
