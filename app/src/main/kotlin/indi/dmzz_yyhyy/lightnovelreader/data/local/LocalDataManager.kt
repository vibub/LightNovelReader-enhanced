package indi.dmzz_yyhyy.lightnovelreader.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.BackupSelection
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.LegacyArchive
import indi.dmzz_yyhyy.lightnovelreader.data.local.backup.SQLiteBackup
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchive
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.LightNovelReaderDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.storage.StorageUsageRepository
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalDataManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: LightNovelReaderDatabase,
    private val storageUsageRepository: StorageUsageRepository
) {
    private val backup get() = SQLiteBackup(context, database)

    suspend fun export(output: OutputStream, selection: BackupSelection) =
        backup.export(output, selection)

    /** 导入当前 SQLite 备份，也兼容历史 CBOR 与带资源清单的 .lnr 归档。 */
    suspend fun import(input: InputStream, overwrite: Boolean) = withContext(Dispatchers.IO) {
        val staging = File.createTempFile("incoming-", ".lnr", context.cacheDir)
        try {
            input.use { source -> staging.outputStream().use { source.copyTo(it) } }
            val sqlite = isSQLiteBackup(staging)
            staging.inputStream().use { source ->
                if (sqlite) backup.import(source, overwrite)
                else importLegacyArchive(source, overwrite)
            }
            storageUsageRepository.invalidateSnapshot()
        } finally {
            staging.delete()
        }
    }

    private fun isSQLiteBackup(file: File): Boolean {
        val zip = file.inputStream().buffered().use { input ->
            input.read() == 'P'.code && input.read() == 'K'.code
        }
        return zip && ZipFile(file).use { it.getEntry("database.sqlite") != null }
    }

    private suspend fun importLegacyArchive(input: InputStream, overwrite: Boolean) {
        val staging = File(context.cacheDir, "legacy-import-${UUID.randomUUID()}").apply { mkdirs() }
        val resources = File(staging, "resources").apply { mkdirs() }
        val convertedDirectory = File(staging, "converted").apply { mkdirs() }
        try {
            val archive = LocalDataArchive.read(input, resources)
            val dataFile = File(staging, "legacy.cbor").also { it.writeBytes(archive.data) }
            val converted = LegacyArchive(context).convertApp(dataFile, convertedDirectory)
            val resourceUriMap = archive.manifest?.resources?.associate { resource ->
                resource.sourceUri to Uri.fromFile(context.filesDir.resolve(resource.targetPath)).toString()
            }.orEmpty()
            rewriteLegacyResourceUris(converted, resourceUriMap)
            if (archive.manifest == null) {
                backup.importFiles(converted, overwrite, legacyArchive = true)
            } else {
                OfflineContentCache(context).restoreFiles(archive.stagingDirectory) {
                    backup.importFiles(converted, overwrite, legacyArchive = true)
                }
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun rewriteLegacyResourceUris(files: List<File>, uriMap: Map<String, String>) {
        if (uriMap.isEmpty()) return
        val cache = OfflineContentCache(context)
        files.forEach { file ->
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.beginTransaction()
                try {
                    db.query("book_information", arrayOf("rowid", "cover_uri"), null, null, null, null, null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val oldUri = cursor.getString(1)
                            val newUri = uriMap[oldUri] ?: continue
                            db.execSQL("UPDATE book_information SET cover_uri = ? WHERE rowid = ?", arrayOf<Any>(newUri, cursor.getLong(0)))
                        }
                    }
                    db.query("chapter_content", arrayOf("rowid", "content"), null, null, null, null, null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val rewritten = runCatching {
                                cache.rewriteImportedChapterContent(
                                    Json.parseToJsonElement(cursor.getString(1)).jsonObject,
                                    uriMap
                                ).toString()
                            }.getOrNull() ?: continue
                            db.execSQL("UPDATE chapter_content SET content = ? WHERE rowid = ?", arrayOf<Any>(rewritten, cursor.getLong(0)))
                        }
                    }
                    db.query("user_data", arrayOf("rowid", "value"), null, null, null, null, null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val value = runCatching { Json.parseToJsonElement(cursor.getString(1)) }.getOrNull()
                                as? JsonPrimitive ?: continue
                            if (!value.isString) continue
                            val newUri = uriMap[value.content] ?: continue
                            db.execSQL("UPDATE user_data SET value = ? WHERE rowid = ?", arrayOf<Any>(JsonPrimitive(newUri).toString(), cursor.getLong(0)))
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    /** 暂存全部旧书源归档, 在同一事务中导入, 提交后再重命名原目录 */
    suspend fun migrateSourceArchives() = withContext(Dispatchers.IO) {
        val folder = File(context.dataDir, "local_data")
        val archives = folder.listFiles()?.filter { it.isFile } ?: return@withContext
        if (archives.isEmpty()) return@withContext
        val staging = File(context.cacheDir, "source-migration-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val selected = database.userDataDao()
                .get(UserDataPath.Settings.Data.WebDataSourceId.identifier())
                ?.let { Json.decodeFromString(Identifier.DataSource.Serializer, it) }
                ?: Identifier.DataSource("lightnovelreader", "Wenku8")
            val reader = LegacyArchive(context)
            val files = archives.filter { reader.sourceIdentity(it) != selected }
                .mapIndexed { index, file -> reader.convertSource(file, File(staging, "$index.sqlite")) }
            backup.importFiles(
                files,
                overwrite = false,
                migrationMarker = Identifier.SettingPath("lightnovelreader", "internal.migrations.source_archives"),
                legacyArchive = true
            )
            // Retire the old archive directory only after the transaction committed.
            val migrated = File(context.dataDir, "local_data_migrated")
            check(!migrated.exists() && folder.renameTo(migrated)) { "Could not retire source archives" }
        } finally {
            staging.deleteRecursively()
        }
    }
}
