package app.vara.core

import app.vara.core.db.Migration
import app.vara.core.db.Schema
import app.vara.core.db.SchemaTooNewException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SchemaTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun schemaOf(d: JdbcSqlDriver) =
        d.query("SELECT type, name, sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY name") {
            Triple(it.string(0), it.string(1), it.string(2).replace(Regex("\\s+"), " "))
        }

    @Test fun freshDatabaseGetsCurrentVersion() {
        JdbcSqlDriver(null).use { d ->
            Schema.migrate(d)
            assertEquals(Schema.VERSION, d.userVersion)
            val tables = schemaOf(d).filter { it.first == "table" }.map { it.second }.toSet()
            assertTrue(tables.containsAll(Schema.tables.map { it.first }))
        }
    }

    @Test fun tableColumnListsMatchTheSchema() {
        JdbcSqlDriver(null).use { d ->
            Schema.migrate(d)
            for ((table, cols) in Schema.tables) {
                val actual = d.query("PRAGMA table_info($table)") { it.string(1) }
                assertEquals("Columns of $table", actual, cols)
            }
        }
    }

    @Test fun reopeningIsANoOp() {
        val f = tmp.newFile("v.db").also { it.delete() }
        JdbcSqlDriver(f).use { Schema.migrate(it) }
        JdbcSqlDriver(f).use { d ->
            val before = schemaOf(d)
            Schema.migrate(d)
            assertEquals(before, schemaOf(d))
        }
    }

    @Test fun prefixedSchemaMatchesMainSchema() {
        val a = tmp.newFile("a.db").also { it.delete() }
        val c = tmp.newFile("c.db").also { it.delete() }
        JdbcSqlDriver(a).use { Schema.migrate(it) }
        JdbcSqlDriver(null).use { d ->
            d.execute("ATTACH DATABASE ? AS snap", listOf(c.path))
            Schema.createStatements("snap.").forEach { d.execute(it) }
            d.execute("DETACH DATABASE snap")
        }
        JdbcSqlDriver(a).use { da -> JdbcSqlDriver(c).use { dc -> assertEquals(schemaOf(da), schemaOf(dc)) } }
    }

    @Test fun newerDatabaseIsRefused() {
        JdbcSqlDriver(null).use { d ->
            d.userVersion = Schema.VERSION + 1
            try {
                Schema.migrate(d)
                fail("expected refusal")
            } catch (e: SchemaTooNewException) {
                assertEquals(Schema.VERSION + 1, e.found)
            }
        }
    }

    /** Checks the migration runner itself with a pretend version 2 and 3. */
    @Test fun migrationsRunInOrderAndKeepData() {
        JdbcSqlDriver(null).use { d ->
            Schema.migrate(d)
            d.insert("INSERT INTO entries (day, created_at, updated_at, text) VALUES ('2026-12-29', 1, 1, 'kept')")
            val steps = mapOf(
                1 to Migration(1) { it.execute("ALTER TABLE entries ADD COLUMN mood INTEGER") },
                2 to Migration(2) { it.execute("UPDATE entries SET mood = 3") },
            )
            Schema.migrate(d, target = 3, steps = steps)
            assertEquals(3, d.userVersion)
            assertEquals(listOf("kept" to 3), d.query("SELECT text, mood FROM entries") { it.string(0) to it.int(1) })
        }
    }

    @Test fun failedMigrationRollsBackEverything() {
        JdbcSqlDriver(null).use { d ->
            Schema.migrate(d)
            val steps = mapOf(
                1 to Migration(1) { it.execute("ALTER TABLE entries ADD COLUMN mood INTEGER") },
                2 to Migration(2) { error("boom") },
            )
            try {
                Schema.migrate(d, target = 3, steps = steps)
                fail("expected failure")
            } catch (_: IllegalStateException) {
            }
            assertEquals(1, d.userVersion)
            assertTrue(d.query("PRAGMA table_info(entries)") { it.string(1) }.none { it == "mood" })
        }
    }

    @Test fun missingMigrationIsAnError() {
        JdbcSqlDriver(null).use { d ->
            Schema.migrate(d)
            try {
                Schema.migrate(d, target = 2, steps = emptyMap())
                fail("expected failure")
            } catch (e: IllegalStateException) {
                assertEquals(1, d.userVersion)
            }
        }
    }
}
