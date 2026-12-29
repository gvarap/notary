package app.vara.core.db

/**
 * The database schema and its migrations.
 *
 * Rules that keep user data safe across app updates:
 * 1. Never edit a released statement in [createStatements]; change the schema only
 *    by bumping [VERSION] and adding a [Migration] from the previous version.
 * 2. [createStatements] always describes the newest schema, so a fresh install and
 *    an upgraded install end up identical. A test checks this.
 * 3. Migrations run inside one transaction: either all of them apply, or none do.
 */
object Schema {
    const val VERSION = 1

    /** Tables copied into backups, with their columns, in an order that respects foreign keys. */
    val tables: List<Pair<String, List<String>>> = listOf(
        "channel_groups" to listOf("id", "name", "position", "collapsed", "created_at"),
        "channels" to listOf(
            "id", "name", "group_id", "pic_kind", "pic_icon", "pic_hue", "pic_file",
            "pinned_pos", "position", "created_at", "deleted_at",
        ),
        "topics" to listOf(
            "id", "channel_id", "name", "pic_kind", "pic_icon", "pic_hue", "pic_file",
            "position", "created_at", "deleted_at",
        ),
        "entries" to listOf(
            "id", "day", "created_at", "updated_at", "text", "starred", "edited", "deleted_at",
        ),
        "notes" to listOf(
            "id", "topic_id", "created_at", "updated_at", "text", "pinned", "edited",
            "remind_at", "deleted_at",
        ),
        "attachments" to listOf(
            "id", "owner_type", "owner_id", "kind", "file", "name", "mime", "size", "url",
            "duration_ms", "extracted_text", "extract_state", "position", "created_at",
        ),
        "summaries" to listOf("period_key", "text", "updated_at"),
        "tags" to listOf("owner_type", "owner_id", "tag"),
    )

    /** Statements for the newest schema. `{p}` is replaced by a schema prefix such as `snap.`. */
    private val createStatements = listOf(
        """CREATE TABLE {p}channel_groups (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            position INTEGER NOT NULL DEFAULT 0,
            collapsed INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL)""",
        """CREATE TABLE {p}channels (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            group_id INTEGER REFERENCES channel_groups(id) ON DELETE SET NULL,
            pic_kind TEXT NOT NULL DEFAULT 'letter',
            pic_icon TEXT,
            pic_hue INTEGER NOT NULL DEFAULT 180,
            pic_file TEXT,
            pinned_pos INTEGER,
            position INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL,
            deleted_at INTEGER)""",
        """CREATE TABLE {p}topics (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            channel_id INTEGER NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
            name TEXT NOT NULL,
            pic_kind TEXT NOT NULL DEFAULT 'icon',
            pic_icon TEXT,
            pic_hue INTEGER NOT NULL DEFAULT 180,
            pic_file TEXT,
            position INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL,
            deleted_at INTEGER)""",
        """CREATE TABLE {p}entries (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            day TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            text TEXT NOT NULL DEFAULT '',
            starred INTEGER NOT NULL DEFAULT 0,
            edited INTEGER NOT NULL DEFAULT 0,
            deleted_at INTEGER)""",
        """CREATE TABLE {p}notes (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            topic_id INTEGER NOT NULL REFERENCES topics(id) ON DELETE CASCADE,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            text TEXT NOT NULL DEFAULT '',
            pinned INTEGER NOT NULL DEFAULT 0,
            edited INTEGER NOT NULL DEFAULT 0,
            remind_at INTEGER,
            deleted_at INTEGER)""",
        """CREATE TABLE {p}attachments (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            owner_type TEXT NOT NULL,
            owner_id INTEGER NOT NULL,
            kind TEXT NOT NULL,
            file TEXT,
            name TEXT NOT NULL DEFAULT '',
            mime TEXT,
            size INTEGER NOT NULL DEFAULT 0,
            url TEXT,
            duration_ms INTEGER NOT NULL DEFAULT 0,
            extracted_text TEXT,
            extract_state INTEGER NOT NULL DEFAULT 0,
            position INTEGER NOT NULL DEFAULT 0,
            created_at INTEGER NOT NULL)""",
        """CREATE TABLE {p}summaries (
            period_key TEXT PRIMARY KEY NOT NULL,
            text TEXT NOT NULL,
            updated_at INTEGER NOT NULL)""",
        """CREATE TABLE {p}tags (
            owner_type TEXT NOT NULL,
            owner_id INTEGER NOT NULL,
            tag TEXT NOT NULL,
            PRIMARY KEY (owner_type, owner_id, tag))""",
        "CREATE INDEX {p}idx_entries_day ON entries(day)",
        "CREATE INDEX {p}idx_notes_topic ON notes(topic_id, created_at)",
        "CREATE INDEX {p}idx_notes_remind ON notes(remind_at)",
        "CREATE INDEX {p}idx_topics_channel ON topics(channel_id)",
        "CREATE INDEX {p}idx_channels_group ON channels(group_id)",
        "CREATE INDEX {p}idx_attachments_owner ON attachments(owner_type, owner_id)",
        "CREATE INDEX {p}idx_tags_tag ON tags(tag)",
    )

    fun createStatements(prefix: String = ""): List<String> =
        createStatements.map { it.replace("{p}", prefix) }

    /** Migrations from version N to N + 1, keyed by N. */
    val migrations: Map<Int, Migration> = mapOf(
        // Example for the future:
        // 1 to Migration(1) { it.execute("ALTER TABLE notes ADD COLUMN color INTEGER") },
    )

    /** Creates or upgrades the schema of [driver] to [VERSION]. */
    fun migrate(driver: SqlDriver, target: Int = VERSION, steps: Map<Int, Migration> = migrations) {
        val current = driver.userVersion
        if (current == target) return
        if (current > target) {
            throw SchemaTooNewException(current, target)
        }
        driver.transaction {
            if (current == 0) {
                createStatements().forEach { driver.execute(it) }
            } else {
                for (v in current until target) {
                    val step = steps[v] ?: error("No migration from schema $v to ${v + 1}")
                    step.apply(driver)
                }
            }
            driver.userVersion = target
        }
    }
}

class Migration(val from: Int, val apply: (SqlDriver) -> Unit)

class SchemaTooNewException(val found: Int, val supported: Int) :
    IllegalStateException("Data is from a newer version of Notary (schema $found, this app supports $supported). Update the app first.")
