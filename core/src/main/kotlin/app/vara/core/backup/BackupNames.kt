package app.vara.core.backup

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * File names for backups. The app was first called Vara, so files made then are named
 * "Vara backup ….vara". They still count as automatic backups, still restore, and are
 * rotated together with the new "Notary backup ….notary" files, oldest first.
 */
object BackupNames {
    const val EXTENSION = "notary"
    private const val PREFIX = "Notary backup "
    private val prefixes = listOf(PREFIX, "Vara backup ")
    private val extensions = listOf(".notary", ".vara")
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm")

    fun autoBackupName(at: LocalDateTime): String = PREFIX + at.format(stamp) + ".$EXTENSION"

    fun exportName(day: LocalDate): String = "Notary export $day.$EXTENSION"

    /** The readable web page export, which opens in any browser. */
    fun pageName(day: LocalDate): String = "Notary $day.html"

    /** True for a file that an automatic backup made, under the old name or the new one. */
    fun isAutoBackup(name: String): Boolean =
        prefixes.any { name.startsWith(it) } && extensions.any { name.endsWith(it) }

    /** The date and time part of an automatic backup's name, for sorting old and new names together. */
    fun sortKey(name: String): String {
        val p = prefixes.firstOrNull { name.startsWith(it) } ?: return ""
        return name.removePrefix(p)
    }

    /** Names of automatic backups to delete so that only the newest [keep] stay. */
    fun toPrune(names: List<String>, keep: Int): List<String> =
        names.filter(::isAutoBackup).sortedByDescending(::sortKey).drop(keep.coerceAtLeast(2))
}
