package indi.dmzz_yyhyy.lightnovelreader.data.local.room.migration

import android.content.ContentValues
import android.database.Cursor
import android.util.Base64
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.converter.ChapterReadingProgressMapConverter
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.insertRow
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.ambiguousCacheBook
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.unscopedCacheBook
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.values
import indi.dmzz_yyhyy.lightnovelreader.utils.convertOldId
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.MessageDigest

/** 将叉版版本 27 的数据迁入带命名空间的共库结构 */
@OptIn(ExperimentalSerializationApi::class)
object NamespacedDataMigration : Migration(27, 28) {
    internal const val UNASSIGNED_READING_DATA_PREFIX = "internal.legacy.user_reading_data.empty_book_id."

    override fun migrate(db: SupportSQLiteDatabase) {
        val source =
            db.query("SELECT value FROM user_data WHERE path = 'settings.data.web_data_source_id'")
                .use {
                    if (it.moveToFirst()) it.getString(0)
                        .convertOldId() else "Wenku8".convertOldId()
                }
        migrateSource(db, source)
    }

    fun migrateSource(db: SupportSQLiteDatabase, source: Identifier.DataSource) {
        db.execSQL("CREATE TABLE datasource (id TEXT NOT NULL, PRIMARY KEY(id))")
        val candidates = mutableMapOf<Int, Identifier.DataSource>(
            -791439186 to "Wenku8".convertOldId(),
            -1488977864 to "-1488977864".convertOldId()
        )
        // 旧版第三方源用原始命名空间与 ID 的哈希；任务中保留的 source_key 优先于猜测。
        val sourceKeys = db.query("SELECT DISTINCT source_id, source_key FROM download_task WHERE source_key != ''").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getInt(0) to cursor.getString(1).convertOldId()) }
        }
        candidates[31 * source.namespace.hashCode() + source.id.hashCode()] = source
        sourceKeys.forEach { (key, value) -> candidates[key] = value }
        fun register(owner: Identifier.DataSource) {
            db.execSQL("INSERT OR IGNORE INTO datasource(id) VALUES (?)", arrayOf(owner.toString()))
        }
        fun resolve(key: Int): Identifier.DataSource = if (key == -1) source else candidates[key]
            ?: key.toString().convertOldId()
        register(source)
        sourceKeys.forEach { register(it.second) }
        migrateCache(db, source, ::resolve, ::register)
        val namespace = source.sourceNamespace
        fun qualify(type: (String, String) -> Identifier, value: String): String =
            source.child(type, value).toString()

        fun ids(type: (String, String) -> Identifier, value: String): String = JsonArray(
            if (value.isEmpty()) emptyList() else value.split(',')
                .map { JsonPrimitive(qualify(type, it)) }
        ).toString()

        val keyColumns = mapOf(
            "user_reading_data" to mapOf(
                "id" to Identifier::Book,
                "last_read_chapter_id" to Identifier::Chapter
            ),
            "book_shelf" to mapOf("id" to Identifier::Bookshelf),
            "book_shelf_book_metadata" to mapOf("id" to Identifier::Book),
            "book_records" to mapOf("book_id" to Identifier::Book),
            "formatting_rule" to mapOf("book_id" to Identifier::Book)
        )
        var unassignedReadingData: ContentValues? = null
        for ((table, columns) in keyColumns) {
            rebuild(db, table, { column, type, notNull ->
                Triple(
                    column, if (table == "book_shelf" && column == "id") "TEXT" else type,
                    notNull && column !in setOf(
                        "lastChapter",
                        "nextChapter",
                        "last_read_chapter_id"
                    )
                )
            }) { row ->
                if (table == "user_reading_data" && row.getAsString("id") == "") {
                    // 旧主键允许空字符串；不猜测书籍归属，保留未经转换的整行。
                    unassignedReadingData = row
                    return@rebuild null
                }
                columns.forEach { (column, type) ->
                    val value = row.getAsString(column)
                    if (value.isNullOrEmpty() && column in setOf(
                            "lastChapter",
                            "nextChapter",
                            "last_read_chapter_id"
                        )
                    ) row.putNull(column)
                    else if (table == "formatting_rule" && value.isEmpty()) row.put(
                        column,
                        Identifier.ALL_BOOKS.toString()
                    )
                    else row.put(column, qualify(type, value))
                }
                when (table) {
                    "book_shelf" -> listOf(
                        "all_book_ids",
                        "pinned_book_ids",
                        "updated_book_ids"
                    ).forEach { row.put(it, ids(Identifier::Book, row.getAsString(it))) }

                    "book_shelf_book_metadata" -> row.put(
                        "book_shelf_ids",
                        ids(Identifier::Bookshelf, row.getAsString("book_shelf_ids"))
                    )

                    "user_reading_data" -> listOf(
                        "current_chapter_reading_progress_map",
                        "max_chapter_reading_progress_map"
                    ).forEach { column ->
                        val old = Cbor.decodeFromByteArray(
                            MapSerializer(
                                String.serializer(),
                                Float.serializer()
                            ), row.getAsByteArray(column)
                        )
                        val migrated: Map<Identifier.Chapter, Float> =
                            old.filterKeys(String::isNotEmpty).mapKeys { source.child(Identifier::Chapter, it.key) }
                        row.put(column, ChapterReadingProgressMapConverter.mapToByteArray(migrated))
                    }

                }
                row
            }
        }
        db.execSQL("ALTER TABLE daily_count RENAME TO legacy_daily_count")
        db.execSQL("CREATE TABLE daily_count (source_namespace TEXT NOT NULL, date INTEGER NOT NULL, time_count BLOB NOT NULL, PRIMARY KEY(source_namespace, date))")
        db.execSQL(
            "INSERT INTO daily_count SELECT ?, date, time_count FROM legacy_daily_count",
            arrayOf(namespace)
        )
        db.execSQL("DROP TABLE legacy_daily_count")
        db.execSQL("ALTER TABLE user_data RENAME TO legacy_user_data")
        db.execSQL("CREATE TABLE user_data (id TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(id))")
        db.query("SELECT path, type, value FROM legacy_user_data ORDER BY path = 'reader.font_family_uri'")
            .use { cursor ->
                while (cursor.moveToNext()) {
                    val path =
                        if (cursor.getString(0) == "reader.font_family_uri") "reader.font_uri" else cursor.getString(
                            0
                        )
                    val owner = if (path in setOf(
                            "reading_books",
                            "bookshelf_order",
                            "search.history",
                            "completed_download_book_list"
                        )
                    ) namespace else if (path.startsWith("reader.scroll_restore_anchor.")) namespace else Identifier.HOST_NAMESPACE
                    // 存储快照含有升级前的未限定书籍 ID，按需重新计算。
                    if (path == "settings.data.storage_usage_snapshot") continue
                    val key = Identifier.SettingPath(owner, path)
                    val value = cursor.getString(2)
                    val json = when (path) {
                        "settings.data.web_data_source_id" -> JsonPrimitive(
                            value.convertOldId().toString()
                        )

                        "reading_books", "local_book_ids" -> Json.parseToJsonElement(
                            ids(
                                Identifier::Book,
                                value
                            )
                        )

                        "completed_download_book_list" -> JsonArray(
                            value.split(',').mapNotNull { item ->
                                val parts = item.trim().split('|', limit = 4).map(String::trim)
                                val bookId = parts.getOrNull(1)?.takeIf(String::isNotEmpty)
                                    ?: return@mapNotNull null
                                val downloadSource = parts.getOrNull(3)?.takeIf(String::isNotEmpty)
                                    ?.convertOldId()
                                    ?: parts.getOrNull(2)?.toIntOrNull()?.let(::resolve)
                                    ?: source
                                register(downloadSource)
                                buildJsonObject {
                                    put("type", parts[0])
                                    put("bookId", downloadSource.child(Identifier::Book, bookId).toString())
                                }
                            })

                        "bookshelf_order" -> Json.parseToJsonElement(
                            ids(
                                Identifier::Bookshelf,
                                value
                            )
                        )

                        else -> legacyJson(cursor.getString(1), value)
                    }
                    db.execSQL(
                        "INSERT OR IGNORE INTO user_data(id, value) VALUES (?, ?)",
                        arrayOf(key.toString(), json.toString())
                    )
                }
            }
        db.execSQL(
            "INSERT OR IGNORE INTO user_data(id, value) VALUES (?, ?)", arrayOf(
                "setting_path:lightnovelreader:settings.data.web_data_source_id",
                JsonPrimitive(source.toString()).toString()
            )
        )
        db.execSQL("DROP TABLE legacy_user_data")
        unassignedReadingData?.let { archiveUnassignedReadingData(db, namespace, it) }
    }

    private fun archiveUnassignedReadingData(db: SupportSQLiteDatabase, namespace: String, row: ContentValues) {
        val payload = buildJsonObject {
            for (column in row.keySet().sorted()) {
                val value = when (val raw = row[column]) {
                    null -> JsonNull
                    is String -> JsonPrimitive(raw)
                    is Number -> JsonPrimitive(raw)
                    is ByteArray -> buildJsonObject { put("base64", Base64.encodeToString(raw, Base64.NO_WRAP)) }
                    else -> error("Unsupported legacy reading data value: $column")
                }
                put(column, value)
            }
        }.toString()
        // 随书源的阅读数据备份，内容摘要避免导入不同旧归档时相互覆盖。
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        val key = Identifier.SettingPath(namespace, UNASSIGNED_READING_DATA_PREFIX + digest)
        db.execSQL("INSERT OR IGNORE INTO user_data(id, value) VALUES (?, ?)", arrayOf(key.toString(), payload))
    }

    // 升级上游 SQLite 归档时，不重复转换已经带命名空间的字段。
    fun upgradeUpstreamArchive(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE linovelib_chapter_bookmark (book_id TEXT NOT NULL, chapter_id TEXT NOT NULL, chapter_title TEXT NOT NULL, updated_at TEXT NOT NULL, remote_updated_at TEXT, sync_state TEXT NOT NULL, PRIMARY KEY(book_id))")
        db.execSQL("CREATE TABLE chapter_download_status (source_id INTEGER NOT NULL, book_id TEXT NOT NULL, chapter_id TEXT NOT NULL, status TEXT NOT NULL, error_message TEXT, updated_at INTEGER NOT NULL, PRIMARY KEY(source_id, book_id, chapter_id))")
        db.execSQL("CREATE INDEX index_chapter_download_status_source_id_book_id ON chapter_download_status(source_id, book_id)")
        db.execSQL("CREATE TABLE download_task (source_id INTEGER NOT NULL, book_id TEXT NOT NULL, source_key TEXT NOT NULL DEFAULT '', queue_all INTEGER NOT NULL DEFAULT 0, constraints_key TEXT NOT NULL DEFAULT '', state TEXT NOT NULL, progress REAL NOT NULL, total INTEGER NOT NULL, processed INTEGER NOT NULL, current_chapter_id TEXT, current_chapter_title TEXT, written_bytes INTEGER NOT NULL DEFAULT 0, waiting_reason TEXT, error_message TEXT, updated_at INTEGER NOT NULL, PRIMARY KEY(source_id, book_id))")
        db.execSQL("CREATE INDEX index_download_task_state ON download_task(state)")
        migrateCache(db, null, null, {})
    }

    private fun migrateCache(
        db: SupportSQLiteDatabase,
        selected: Identifier.DataSource?,
        resolve: ((Int) -> Identifier.DataSource)?,
        register: (Identifier.DataSource) -> Unit
    ) {
        val owners = mutableMapOf<Identifier.Chapter, Identifier.Book?>()
        fun <T : Identifier> of(owner: Identifier.DataSource?, id: String, factory: (String, String) -> T): T =
            if (owner == null) {
                @Suppress("UNCHECKED_CAST")
                (Identifier.parse(id) as T)
            } else owner.child(factory, id)
        fun owner(row: ContentValues): Identifier.DataSource? = resolve?.invoke(row.getAsInteger("source_id"))
            ?.also(register)
        fun replaceTable(table: String, sql: String, order: String = "", transform: (ContentValues) -> Unit) {
            db.execSQL("ALTER TABLE `$table` RENAME TO `old_$table`")
            db.execSQL(sql)
            db.query("SELECT * FROM `old_$table` $order").use { cursor ->
                while (cursor.moveToNext()) {
                    val row = cursor.values()
                    transform(row)
                    row.remove("source_id")
                    db.insertRow(table, row, replace = true)
                }
            }
            db.execSQL("DROP TABLE `old_$table`")
        }
        val order = if (selected == null) "" else "ORDER BY source_id != -1"
        if (selected != null) replaceTable("book_information",
            "CREATE TABLE book_information (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, subtitle TEXT NOT NULL, cover_uri TEXT NOT NULL, author TEXT NOT NULL, description TEXT NOT NULL, tags TEXT NOT NULL, publishing_house TEXT NOT NULL, word_count TEXT NOT NULL, last_update TEXT NOT NULL, is_complete INTEGER NOT NULL)", order) { row ->
            row.put("id", of(owner(row), row.getAsString("id"), Identifier::Book).toString())
        }
        replaceTable("volume", "CREATE TABLE volume (book_id TEXT NOT NULL, volume_id TEXT NOT NULL, volume_title TEXT NOT NULL, chapter_id_list TEXT NOT NULL, volume_index INTEGER NOT NULL, PRIMARY KEY(book_id, volume_id))", order) { row ->
            val owner = owner(row)
            val book = of(owner, row.getAsString("book_id"), Identifier::Book)
            val ids = row.getAsString("chapter_id_list")
            val chapters = if (owner == null) Json.decodeFromString<List<Identifier.Chapter>>(ids)
                else ids.split(',').filter(String::isNotEmpty).map { owner.child(Identifier::Chapter, it) }
            chapters.forEach { id ->
                // 不把无法唯一归属的旧正文分给任意一本书。
                if (id !in owners) owners[id] = book
                else if (owners[id] != book) owners[id] = null
            }
            row.put("book_id", book.toString())
            row.put("volume_id", of(owner, row.getAsString("volume_id"), Identifier::Volume).toString())
            row.put("chapter_id_list", Json.encodeToString(chapters))
        }
        db.execSQL("CREATE INDEX index_volume_volume_id ON volume(volume_id)")
        for (table in listOf("chapter_information", "chapter_content")) {
            val body = if (table == "chapter_content") ", content TEXT NOT NULL, lastChapter TEXT, nextChapter TEXT" else ""
            replaceTable(table, "CREATE TABLE $table (book_id TEXT NOT NULL, id TEXT NOT NULL, title TEXT NOT NULL$body, PRIMARY KEY(book_id, id))", order) { row ->
                val owner = owner(row)
                val id = of(owner, row.getAsString("id"), Identifier::Chapter)
                val book = row.getAsString("book_id")?.takeIf(String::isNotEmpty)?.let { of(owner, it, Identifier::Book) }
                    ?: if (id in owners) owners[id] ?: ambiguousCacheBook(id.namespace)
                    else unscopedCacheBook(id.namespace)
                row.put("id", id.toString())
                row.put("book_id", book.toString())
                if (table == "chapter_content" && owner != null) {
                    for (column in listOf("lastChapter", "nextChapter")) {
                        val other = row.getAsString(column)?.takeIf(String::isNotEmpty)?.let { owner.child(Identifier::Chapter, it) }
                        row.put(column, other?.toString())
                    }
                    row.put("content", migrateComponentIds(row.getAsString("content")))
                }
            }
            db.execSQL("CREATE INDEX index_${table}_id ON $table(id)")
        }
    }

    private fun legacyJson(type: String, value: String): JsonElement = when (type) {
        "String", "Uri", "Color" -> JsonPrimitive(value)
        "StringList" -> JsonArray(
            if (value.isEmpty()) emptyList() else value.split(',').map(::JsonPrimitive)
        )

        "IntList" -> JsonArray(
            value.split(',').mapNotNull { it.toIntOrNull()?.let(::JsonPrimitive) })

        "Boolean" -> value.toBooleanStrictOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(value)
        // 旧 BooleanUserData 将类型误写为 Float, 按实际内容保留布尔值
        "Float" -> if (value == "true" || value == "false") JsonPrimitive(value.toBooleanStrict()) else value.toFloatOrNull()?.takeIf(Float::isFinite)?.let(::JsonPrimitive) ?: JsonPrimitive(value)

        "Int" -> value.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(value)
        else -> JsonPrimitive(value)
    }

    private fun migrateComponentIds(content: String): String {
        val root = Json.parseToJsonElement(content).jsonObject
        val components = root["components"] as? JsonArray ?: return content
        return JsonObject(root + ("components" to JsonArray(components.map { value ->
            val component = value.jsonObject
            val old = component["id"]?.jsonPrimitive?.content ?: return@map value
            if (old.startsWith("content_component:")) return@map value
            val parts = old.split(':', limit = 2)
            val id = if (parts.size == 2) Identifier.ContentComponent(parts[0], parts[1])
            else Identifier.ContentComponent(Identifier.HOST_NAMESPACE, old)
            JsonObject(component + ("id" to JsonPrimitive(id.toString())))
        }))).toString()
    }

    /** 按旧表的列重建表结构, 保留默认值、主键和索引 */
    private fun rebuild(
        db: SupportSQLiteDatabase,
        table: String,
        column: (String, String, Boolean) -> Triple<String, String, Boolean>,
        transform: (ContentValues) -> ContentValues?
    ) {
        data class Column(
            val name: String,
            val type: String,
            val notNull: Boolean,
            val default: String?,
            val pk: Int
        )

        val columns = db.query("PRAGMA table_info(`$table`)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(
                    Column(
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getInt(3) != 0,
                        cursor.getString(4),
                        cursor.getInt(5)
                    )
                )
            }
        }
        val indexes = db.query(
            "SELECT sql FROM sqlite_master WHERE type = 'index' AND tbl_name = ? AND sql IS NOT NULL",
            arrayOf(table)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
        val originalSql = db.query("SELECT sql FROM sqlite_master WHERE name = ?", arrayOf(table))
            .use { it.moveToFirst(); it.getString(0) }
        val autoIncrement = originalSql.contains("AUTOINCREMENT", ignoreCase = true)
        db.execSQL("ALTER TABLE `$table` RENAME TO `legacy_$table`")
        val definitions = columns.map { old ->
            val (name, type, notNull) = column(old.name, old.type, old.notNull)
            "`$name` $type" + (if (notNull) " NOT NULL" else "") +
                    (if (old.default != null) " DEFAULT ${old.default}" else "") +
                    (if (autoIncrement && old.pk != 0) " PRIMARY KEY AUTOINCREMENT" else "")
        }.toMutableList()
        val primary = columns.filter { it.pk != 0 }.sortedBy { it.pk }
        if (primary.isNotEmpty() && !autoIncrement) definitions.add("PRIMARY KEY (" + primary.joinToString { "`${it.name}`" } + ")")
        db.execSQL("CREATE TABLE `$table` (${definitions.joinToString()})")
        db.query("SELECT * FROM `legacy_$table`").use { cursor ->
            while (cursor.moveToNext()) {
                val row = ContentValues()
                columns.forEachIndexed { index, c ->
                    when (cursor.getType(index)) {
                        Cursor.FIELD_TYPE_NULL -> row.putNull(c.name)
                        Cursor.FIELD_TYPE_INTEGER -> row.put(c.name, cursor.getLong(index))
                        Cursor.FIELD_TYPE_FLOAT -> row.put(c.name, cursor.getDouble(index))
                        Cursor.FIELD_TYPE_BLOB -> row.put(c.name, cursor.getBlob(index))
                        else -> row.put(c.name, cursor.getString(index))
                    }
                }
                transform(row)?.let { db.insertRow(table, it) }
            }
        }
        db.execSQL("DROP TABLE `legacy_$table`")
        indexes.forEach(db::execSQL)
    }
}
