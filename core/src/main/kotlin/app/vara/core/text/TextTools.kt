package app.vara.core.text

/** Helpers for the plain-text format used in entries and notes. */
object TextTools {
    /** A tag is `#` followed by letters, digits, `_` or `-`, at the start or after a space. */
    private val tagRegex = Regex("""(?<=^|\s)#([\p{L}\p{N}_][\p{L}\p{M}\p{N}_-]*)""")
    private val checklistRegex = Regex("""^\[( |x|X)\] ?(.*)$""")
    private val urlRegex = Regex("""https?://[^\s<>"]+[^\s<>".,;:!?)\]]""", RegexOption.IGNORE_CASE)

    /** Tags in [text], lowercased, without `#`, in order of first appearance. */
    fun tags(text: String): List<String> =
        tagRegex.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()

    fun tagRanges(text: String): List<IntRange> = tagRegex.findAll(text).map { it.range }.toList()

    fun urls(text: String): List<String> = urlRegex.findAll(text).map { it.value }.distinct().toList()
    fun urlRanges(text: String): List<IntRange> = urlRegex.findAll(text).map { it.range }.toList()

    sealed interface Line {
        data class Plain(val text: String) : Line
        data class Check(val done: Boolean, val text: String) : Line
    }

    fun lines(text: String): List<Line> = text.split('\n').map { line ->
        checklistRegex.matchEntire(line)?.let { Line.Check(it.groupValues[1] != " ", it.groupValues[2]) }
            ?: Line.Plain(line)
    }

    fun isChecklistLine(line: String) = checklistRegex.matches(line)

    /** Flips the checkbox on line [index]. Returns [text] unchanged if that line has none. */
    fun toggleCheck(text: String, index: Int): String {
        val ls = text.split('\n').toMutableList()
        if (index !in ls.indices) return text
        val m = checklistRegex.matchEntire(ls[index]) ?: return text
        val done = m.groupValues[1] != " "
        ls[index] = (if (done) "[ ] " else "[x] ") + m.groupValues[2]
        return ls.joinToString("\n")
    }

    /** Appends an empty checklist item on a new line. */
    fun appendCheckItem(text: String): String = when {
        text.isEmpty() -> "[ ] "
        text.endsWith("\n") -> "$text[ ] "
        else -> "$text\n[ ] "
    }

    /** One-line preview: checkboxes become ○ and ✓, whitespace collapses. */
    fun preview(text: String, max: Int = 140): String {
        val s = text.split('\n').joinToString(" ") { line ->
            checklistRegex.matchEntire(line)?.let { (if (it.groupValues[1] != " ") "✓ " else "○ ") + it.groupValues[2] } ?: line
        }.replace(Regex("\\s+"), " ").trim()
        return if (s.length > max) s.take(max - 1).trimEnd() + "…" else s
    }

    fun checklistProgress(text: String): Pair<Int, Int>? {
        val checks = lines(text).filterIsInstance<Line.Check>()
        return if (checks.isEmpty()) null else checks.count { it.done } to checks.size
    }
}
