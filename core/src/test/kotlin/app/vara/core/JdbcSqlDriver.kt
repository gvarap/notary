package app.vara.core

import app.vara.core.db.SqlDriver
import app.vara.core.db.SqlRow
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/** Test driver over sqlite-jdbc, with the same settings the app uses. */
class JdbcSqlDriver(file: File?) : SqlDriver {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite:" + (file?.path ?: ":memory:")).apply {
        createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }
    private var depth = 0

    private fun prepare(sql: String, args: List<Any?>): PreparedStatement = conn.prepareStatement(sql).apply {
        args.forEachIndexed { i, a ->
            when (a) {
                null -> setObject(i + 1, null)
                is Boolean -> setLong(i + 1, if (a) 1 else 0)
                is Int -> setLong(i + 1, a.toLong())
                is Long -> setLong(i + 1, a)
                is Double -> setDouble(i + 1, a)
                is String -> setString(i + 1, a)
                is ByteArray -> setBytes(i + 1, a)
                else -> error("Unsupported argument ${a::class}")
            }
        }
    }

    override fun execute(sql: String, args: List<Any?>) {
        prepare(sql, args).use { it.execute() }
    }

    override fun insert(sql: String, args: List<Any?>): Long {
        prepare(sql, args).use { it.executeUpdate() }
        return conn.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
    }

    override fun update(sql: String, args: List<Any?>): Int = prepare(sql, args).use { it.executeUpdate() }

    override fun <T> query(sql: String, args: List<Any?>, mapper: (SqlRow) -> T): List<T> =
        prepare(sql, args).use { st ->
            st.executeQuery().use { rs ->
                val row = Row(rs)
                buildList { while (rs.next()) add(mapper(row)) }
            }
        }

    override fun <T> transaction(block: () -> T): T {
        if (depth == 0) conn.autoCommit = false
        depth++
        var ok = false
        try {
            val r = block()
            ok = true
            return r
        } finally {
            depth--
            if (depth == 0) {
                if (ok) conn.commit() else conn.rollback()
                conn.autoCommit = true
            } else if (!ok) {
                // Let the outermost transaction roll back.
            }
        }
    }

    override val inTransaction: Boolean get() = depth > 0

    override var userVersion: Int
        get() = query("PRAGMA user_version") { it.int(0) }.first()
        set(v) = execute("PRAGMA user_version = $v")

    override fun close() = conn.close()

    private class Row(private val rs: ResultSet) : SqlRow {
        override fun long(index: Int) = rs.getLong(index + 1)
        override fun longOrNull(index: Int): Long? = rs.getLong(index + 1).takeUnless { rs.wasNull() }
        override fun string(index: Int): String = rs.getString(index + 1) ?: ""
        override fun stringOrNull(index: Int): String? = rs.getString(index + 1)
        override fun value(index: Int): Any? = when (val v = rs.getObject(index + 1)) {
            is Int -> v.toLong()
            else -> v
        }
    }
}
