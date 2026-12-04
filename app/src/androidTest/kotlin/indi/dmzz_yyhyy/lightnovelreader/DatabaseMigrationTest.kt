package indi.dmzz_yyhyy.lightnovelreader

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.LightNovelReaderDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.converter.ChapterReadingProgressMapConverter
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.migration.NamespacedDataMigration
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
class DatabaseMigrationTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private var helper: SupportSQLiteOpenHelper? = null

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        databaseName = "migration-test-${System.nanoTime()}.db"
        context.deleteDatabase(databaseName)
        createVersion22Database()
    }

    @After
    fun tearDown() {
        helper?.close()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migration22To23AddsSourceScopedKeysAndPreservesRows() {
        helper = openVersion23Database()
        val database = helper!!.writableDatabase

        assertEquals(
            listOf("source_id", "id"),
            database.primaryKeyColumns("book_information")
        )
        assertEquals(
            listOf("source_id", "book_id", "volume_id"),
            database.primaryKeyColumns("volume")
        )
        assertEquals(
            listOf("source_id", "book_id", "id"),
            database.primaryKeyColumns("chapter_information")
        )

        database.query(
            "select source_id, id, title from book_information where id = ?",
            arrayOf("legacy-book")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(-1, cursor.getInt(0))
            assertEquals("legacy-book", cursor.getString(1))
            assertEquals("Legacy book", cursor.getString(2))
        }
        database.query(
            "select source_id, book_id, volume_id from volume where volume_id = ?",
            arrayOf("legacy-volume")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(-1, cursor.getInt(0))
            assertEquals("legacy-book", cursor.getString(1))
            assertEquals("legacy-volume", cursor.getString(2))
        }
        database.query(
            "select source_id, book_id, id, title from chapter_information where id = ?",
            arrayOf("legacy-chapter")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(-1, cursor.getInt(0))
            assertEquals("", cursor.getString(1))
            assertEquals("legacy-chapter", cursor.getString(2))
            assertEquals("Legacy chapter", cursor.getString(3))
        }
    }

    @Test
    @OptIn(ExperimentalSerializationApi::class)
    fun migrationPreservesReadingRecordWithoutBookId() {
        val file = context.getDatabasePath("$databaseName-legacy-reading")
        val time = "2026-01-02T03:04:05"
        val progress = Cbor.encodeToByteArray(mapOf("chapter-1" to 0.25f))
        val orphanProgress = Cbor.encodeToByteArray(mapOf("old-chapter" to 0.5f))
        val orphanMaxProgress = Cbor.encodeToByteArray(mapOf("old-chapter" to 0.75f))
        val namespace = "lightnovelreader.Wenku8"
        val book = Identifier.Book(namespace, "legacy-book")
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
                context.assets.open("migration/v17.sql").bufferedReader().useLines { lines ->
                    lines.filter(String::isNotBlank).forEach { old.execSQL(it) }
                }
                old.execSQL(
                    "INSERT INTO user_reading_data VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>("", time, 123, 0.5, "old-chapter", "旧章", orphanProgress, orphanMaxProgress)
                )
                old.execSQL(
                    "INSERT INTO user_reading_data VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(book.id, time, 60, 0.25, "", "", progress, progress)
                )
                old.version = 17
            }
            val room = LightNovelReaderDatabase.openFile(context, file)
            try {
                // 用 Room 打开旧库直到 v29，验证真实注册的迁移链和最终 schema。
                val migrated = room.openHelper.writableDatabase
                assertEquals(29, migrated.version)
                migrated.query(
                    "SELECT id, total_read_time, last_read_chapter_id, current_chapter_reading_progress_map " +
                        "FROM user_reading_data"
                ).use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals(book.toString(), row.getString(0))
                    assertEquals(60, row.getInt(1))
                    assertTrue(row.isNull(2))
                    assertEquals(
                        mapOf(Identifier.Chapter(namespace, "chapter-1") to 0.25f),
                        ChapterReadingProgressMapConverter.byteArrayToMap(row.getBlob(3))
                    )
                    assertFalse(row.moveToNext())
                }

                val archiveKeyPrefix = Identifier.SettingPath(
                    namespace, NamespacedDataMigration.UNASSIGNED_READING_DATA_PREFIX
                ).toString()
                migrated.query(
                    "SELECT value FROM user_data WHERE substr(id, 1, length(?)) = ?",
                    arrayOf(archiveKeyPrefix, archiveKeyPrefix)
                ).use { row ->
                    assertTrue(row.moveToFirst())
                    val saved = Json.parseToJsonElement(row.getString(0)).jsonObject
                    assertEquals("", saved.getValue("id").jsonPrimitive.content)
                    assertEquals(time, saved.getValue("last_read_time").jsonPrimitive.content)
                    assertEquals("123", saved.getValue("total_read_time").jsonPrimitive.content)
                    assertEquals("0.5", saved.getValue("reading_progress").jsonPrimitive.content)
                    assertEquals("old-chapter", saved.getValue("last_read_chapter_id").jsonPrimitive.content)
                    assertEquals("旧章", saved.getValue("last_read_chapter_title").jsonPrimitive.content)
                    val expectedProgress = mapOf(
                        "current_chapter_reading_progress_map" to orphanProgress,
                        "max_chapter_reading_progress_map" to orphanMaxProgress
                    )
                    for ((column, bytes) in expectedProgress) {
                        val base64 = saved.getValue(column).jsonObject.getValue("base64").jsonPrimitive.content
                        assertArrayEquals(bytes, Base64.decode(base64, Base64.NO_WRAP))
                    }
                    assertFalse(row.moveToNext())
                }
            } finally {
                room.close()
            }
        } finally {
            context.deleteDatabase(file.name)
        }
    }

    private fun createVersion22Database() {
        val helper = createHelper(
            callback = object : SupportSQLiteOpenHelper.Callback(22) {
                override fun onCreate(database: SupportSQLiteDatabase) {
                    database.execSQL(
                        """
                        CREATE TABLE book_information (
                            id TEXT NOT NULL,
                            title TEXT NOT NULL,
                            subtitle TEXT NOT NULL,
                            cover_uri TEXT NOT NULL,
                            author TEXT NOT NULL,
                            description TEXT NOT NULL,
                            tags TEXT NOT NULL,
                            publishing_house TEXT NOT NULL,
                            word_count TEXT NOT NULL,
                            last_update TEXT NOT NULL,
                            is_complete INTEGER NOT NULL,
                            PRIMARY KEY(id)
                        )
                        """
                    )
                    database.execSQL(
                        """
                        CREATE TABLE volume (
                            book_id TEXT NOT NULL,
                            volume_id TEXT NOT NULL,
                            volume_title TEXT NOT NULL,
                            chapter_id_list TEXT NOT NULL,
                            volume_index INTEGER NOT NULL,
                            PRIMARY KEY(volume_id)
                        )
                        """
                    )
                    database.execSQL(
                        """
                        CREATE TABLE chapter_information (
                            id TEXT NOT NULL,
                            title TEXT NOT NULL,
                            PRIMARY KEY(id)
                        )
                        """
                    )
                    database.execSQL(
                        """
                        CREATE TABLE download_task (
                            source_id INTEGER NOT NULL,
                            book_id TEXT NOT NULL,
                            state TEXT NOT NULL,
                            progress REAL NOT NULL,
                            total INTEGER NOT NULL,
                            processed INTEGER NOT NULL,
                            source_key TEXT NOT NULL DEFAULT '',
                            current_chapter_id TEXT,
                            current_chapter_title TEXT,
                            estimated_bytes INTEGER NOT NULL DEFAULT 0,
                            written_bytes INTEGER NOT NULL DEFAULT 0,
                            waiting_reason TEXT,
                            error_message TEXT,
                            updated_at INTEGER NOT NULL,
                            PRIMARY KEY(source_id, book_id)
                        )
                        """
                    )
                    database.execSQL(
                        """
                        INSERT INTO download_task(
                            source_id, book_id, state, progress, total, processed,
                            updated_at
                        ) VALUES (7, 'legacy-download', 'RUNNING', 0, 0, 0, 0)
                        """
                    )
                    database.execSQL(
                        """
                        INSERT INTO book_information VALUES (
                            'legacy-book', 'Legacy book', '', '', '', '', '', '',
                            '1', '2026-01-01T00:00:00', 0
                        )
                        """
                    )
                    database.execSQL(
                        """
                        INSERT INTO volume VALUES (
                            'legacy-book', 'legacy-volume', 'Legacy volume', 'legacy-chapter', 0
                        )
                        """
                    )
                    database.execSQL(
                        """
                        INSERT INTO chapter_information VALUES (
                            'legacy-chapter', 'Legacy chapter'
                        )
                        """
                    )
                }

                override fun onUpgrade(
                    database: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            }
        )
        helper.writableDatabase.close()
        helper.close()
    }

    @Test
    fun migration23To24AddsQueueAllWithSafeDefault() {
        helper = openVersion24Database()
        val database = helper!!.writableDatabase

        database.query(
            "select queue_all from download_task where source_id = ? and book_id = ?",
            arrayOf("7", "legacy-download")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
    }

    @Test
    fun migration24To25AddsConstraintsKeyWithSafeDefault() {
        helper = openVersion25Database()
        val database = helper!!.writableDatabase

        database.query(
            "select constraints_key from download_task where source_id = ? and book_id = ?",
            arrayOf("7", "legacy-download")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(0))
        }
    }

    @Test
    fun migration25To26RemovesEstimatedBytesAndKeepsWrittenBytes() {
        helper = openVersion26Database()
        val database = helper!!.writableDatabase

        val columns = database.query("pragma table_info(download_task)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(nameIndex))
            }
        }
        assertTrue("estimated_bytes" !in columns)
        assertTrue("written_bytes" in columns)
        database.query(
            "select state from download_task where source_id = ? and book_id = ?",
            arrayOf("7", "legacy-download")
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("RUNNING", cursor.getString(0))
        }
    }

    private fun openVersion23Database(): SupportSQLiteOpenHelper = createHelper(
        callback = object : SupportSQLiteOpenHelper.Callback(23) {
            override fun onCreate(database: SupportSQLiteDatabase) = Unit

            override fun onUpgrade(
                database: SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) {
                if (oldVersion < 23) {
                    LightNovelReaderDatabase.MIGRATION_22_23.migrate(database)
                }
            }
        }
    )

    private fun openVersion24Database(): SupportSQLiteOpenHelper = createHelper(
        callback = object : SupportSQLiteOpenHelper.Callback(24) {
            override fun onCreate(database: SupportSQLiteDatabase) = Unit

            override fun onUpgrade(
                database: SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) {
                if (oldVersion < 23) {
                    LightNovelReaderDatabase.MIGRATION_22_23.migrate(database)
                }
                if (oldVersion < 24) {
                    LightNovelReaderDatabase.MIGRATION_23_24.migrate(database)
                }
            }
        }
    )

    private fun openVersion25Database(): SupportSQLiteOpenHelper = createHelper(
        callback = object : SupportSQLiteOpenHelper.Callback(25) {
            override fun onCreate(database: SupportSQLiteDatabase) = Unit

            override fun onUpgrade(
                database: SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) {
                if (oldVersion < 23) {
                    LightNovelReaderDatabase.MIGRATION_22_23.migrate(database)
                }
                if (oldVersion < 24) {
                    LightNovelReaderDatabase.MIGRATION_23_24.migrate(database)
                }
                if (oldVersion < 25) {
                    LightNovelReaderDatabase.MIGRATION_24_25.migrate(database)
                }
            }
        }
    )

    private fun openVersion26Database(): SupportSQLiteOpenHelper = createHelper(
        callback = object : SupportSQLiteOpenHelper.Callback(26) {
            override fun onCreate(database: SupportSQLiteDatabase) = Unit

            override fun onUpgrade(
                database: SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) {
                if (oldVersion < 23) {
                    LightNovelReaderDatabase.MIGRATION_22_23.migrate(database)
                }
                if (oldVersion < 24) {
                    LightNovelReaderDatabase.MIGRATION_23_24.migrate(database)
                }
                if (oldVersion < 25) {
                    LightNovelReaderDatabase.MIGRATION_24_25.migrate(database)
                }
                if (oldVersion < 26) {
                    LightNovelReaderDatabase.MIGRATION_25_26.migrate(database)
                }
            }
        }
    )

    private fun createHelper(
        callback: SupportSQLiteOpenHelper.Callback
    ): SupportSQLiteOpenHelper = FrameworkSQLiteOpenHelperFactory().create(
        SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(callback)
            .build()
    )

    private fun SupportSQLiteDatabase.primaryKeyColumns(tableName: String): List<String> =
        query("pragma table_info($tableName)").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            val primaryKeyIndex = cursor.getColumnIndexOrThrow("pk")
            buildList {
                while (cursor.moveToNext()) {
                    val primaryKeyPosition = cursor.getInt(primaryKeyIndex)
                    if (primaryKeyPosition > 0) {
                        add(primaryKeyPosition to cursor.getString(nameIndex))
                    }
                }
            }.sortedBy { it.first }.map { it.second }
        }
}
