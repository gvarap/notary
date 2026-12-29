package app.vara.core.db

import java.io.Closeable

/**
 * A minimal SQLite driver. The Android app implements it over the framework
 * SQLiteDatabase, and tests implement it over JDBC, so every query in
 * [app.vara.core.store.VaraStore] runs the same way on both.
 */
interface SqlDriver : Closeable {
    /** Runs a statement that returns no rows. */
    fun execute(sql: String, args: List<Any?> = emptyList())

    /** Runs an INSERT and returns the new row id. */
    fun insert(sql: String, args: List<Any?> = emptyList()): Long

    /** Runs an UPDATE or DELETE and returns the number of changed rows. */
    fun update(sql: String, args: List<Any?> = emptyList()): Int

    fun <T> query(sql: String, args: List<Any?> = emptyList(), mapper: (SqlRow) -> T): List<T>

    /** Runs [block] in a transaction. Nested calls join the outer transaction. */
    fun <T> transaction(block: () -> T): T

    /** True while a transaction is open on this driver. */
    val inTransaction: Boolean

    var userVersion: Int
}

interface SqlRow {
    fun long(index: Int): Long
    fun longOrNull(index: Int): Long?
    fun int(index: Int): Int = long(index).toInt()
    fun intOrNull(index: Int): Int? = longOrNull(index)?.toInt()
    fun bool(index: Int): Boolean = long(index) != 0L
    fun string(index: Int): String
    fun stringOrNull(index: Int): String?

    /** The raw value: Long, Double, String, ByteArray or null. */
    fun value(index: Int): Any?
}

fun SqlDriver.queryLong(sql: String, args: List<Any?> = emptyList()): Long =
    query(sql, args) { it.longOrNull(0) ?: 0L }.firstOrNull() ?: 0L
