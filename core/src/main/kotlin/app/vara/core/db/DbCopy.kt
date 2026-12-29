package app.vara.core.db

/** Copies every table in [Schema.tables] between two databases that have the same schema. */
object DbCopy {
    private const val BATCH = 1000

    /**
     * Copies all rows from [from] into [to]. The caller decides on transactions; reading
     * inside a transaction on [from] gives a consistent snapshot.
     */
    fun copyAll(from: SqlDriver, to: SqlDriver) {
        for ((table, cols) in Schema.tables) {
            val colList = cols.joinToString(", ")
            val insert = "INSERT INTO $table ($colList) VALUES (${cols.joinToString(", ") { "?" }})"
            var lastRowId = Long.MIN_VALUE
            while (true) {
                val rows = from.query(
                    "SELECT rowid, $colList FROM $table WHERE rowid > ? ORDER BY rowid LIMIT $BATCH",
                    listOf(lastRowId),
                ) { r -> r.long(0) to List(cols.size) { r.value(it + 1) } }
                if (rows.isEmpty()) break
                rows.forEach { (_, values) -> to.insert(insert, values) }
                lastRowId = rows.last().first
            }
        }
    }

    fun deleteAll(db: SqlDriver) {
        Schema.tables.asReversed().forEach { (table, _) -> db.execute("DELETE FROM $table") }
    }

    fun integrityOk(db: SqlDriver): Boolean =
        db.query("PRAGMA integrity_check") { it.string(0) }.firstOrNull() == "ok"
}
