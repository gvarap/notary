package app.vara.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.vara.core.db.SqlDriver
import app.vara.core.db.SqlRow
import java.io.File

/**
 * [SqlDriver] over the framework SQLite. The schema itself is created and upgraded by
 * [app.vara.core.db.Schema], so this helper never touches it.
 */
class AndroidSqlDriver private constructor(private val db: SQLiteDatabase) : SqlDriver {

    override fun execute(sql: String, args: List<Any?>) {
        if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, args.map(::bindable).toTypedArray())
    }

    override fun insert(sql: String, args: List<Any?>): Long = db.compileStatement(sql).use { st ->
        bind(st, args)
        st.executeInsert()
    }

    override fun update(sql: String, args: List<Any?>): Int = db.compileStatement(sql).use { st ->
        bind(st, args)
        st.executeUpdateDelete()
    }

    override fun <T> query(sql: String, args: List<Any?>, mapper: (SqlRow) -> T): List<T> {
        // rawQueryWithFactory lets us bind longs as numbers, so comparisons with INTEGER columns work.
        val cursor = db.rawQueryWithFactory({ _, driver, editTable, q ->
            args.forEachIndexed { i, a ->
                when (a) {
                    null -> q.bindNull(i + 1)
                    is Long -> q.bindLong(i + 1, a)
                    is Int -> q.bindLong(i + 1, a.toLong())
                    is Boolean -> q.bindLong(i + 1, if (a) 1 else 0)
                    is Double -> q.bindDouble(i + 1, a)
                    is ByteArray -> q.bindBlob(i + 1, a)
                    else -> q.bindString(i + 1, a.toString())
                }
            }
            android.database.sqlite.SQLiteCursor(driver, editTable, q)
        }, sql, null, "")
        return cursor.use { c ->
            val row = Row(c)
            buildList { while (c.moveToNext()) add(mapper(row)) }
        }
    }

    override fun <T> transaction(block: () -> T): T {
        db.beginTransactionNonExclusive()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    override val inTransaction: Boolean get() = db.inTransaction()

    override var userVersion: Int
        get() = db.version
        set(v) { db.version = v }

    override fun close() {
        db.close()
    }

    private fun bind(st: android.database.sqlite.SQLiteStatement, args: List<Any?>) {
        args.forEachIndexed { i, a ->
            when (a) {
                null -> st.bindNull(i + 1)
                is Long -> st.bindLong(i + 1, a)
                is Int -> st.bindLong(i + 1, a.toLong())
                is Boolean -> st.bindLong(i + 1, if (a) 1 else 0)
                is Double -> st.bindDouble(i + 1, a)
                is ByteArray -> st.bindBlob(i + 1, a)
                else -> st.bindString(i + 1, a.toString())
            }
        }
    }

    private fun bindable(a: Any?): Any? = when (a) {
        is Boolean -> if (a) 1L else 0L
        is Int -> a.toLong()
        else -> a
    }

    private class Row(private val c: Cursor) : SqlRow {
        override fun long(index: Int) = c.getLong(index)
        override fun longOrNull(index: Int): Long? = if (c.isNull(index)) null else c.getLong(index)
        override fun string(index: Int): String = c.getString(index) ?: ""
        override fun stringOrNull(index: Int): String? = if (c.isNull(index)) null else c.getString(index)
        override fun value(index: Int): Any? = when (c.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> c.getLong(index)
            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(index)
            Cursor.FIELD_TYPE_BLOB -> c.getBlob(index)
            else -> c.getString(index)
        }
    }

    companion object {
        /**
         * Opens a database file with write-ahead logging (fast, crash-safe writes) and foreign
         * keys on. The schema is created and upgraded by Schema, not here.
         */
        fun open(file: File): AndroidSqlDriver {
            file.parentFile?.mkdirs()
            val db = SQLiteDatabase.openDatabase(
                file.path, null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
            )
            db.setForeignKeyConstraintsEnabled(true)
            return AndroidSqlDriver(db)
        }

        fun openMain(context: Context): AndroidSqlDriver = open(context.getDatabasePath("vara.db"))
    }
}
