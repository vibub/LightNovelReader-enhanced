package indi.dmzz_yyhyy.lightnovelreader.data.local.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.local.OfflineContentCache
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchive
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchive.ResourceFile
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchiveManifest
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.Locale

internal class SQLiteBackupResources(private val context: Context) {
    private val cache = OfflineContentCache(context)

    fun collect(
        db: SupportSQLiteDatabase,
        staging: File,
        checkActive: () -> Unit
    ): List<ResourceFile> {
        val seenUris = mutableSetOf<String>()
        val usedPaths = mutableSetOf<String>()
        val files = mutableListOf<ResourceFile>()
        val filesDir = context.filesDir.canonicalFile
        visitUris(db, legacy = false, checkActive = checkActive) { value ->
            val uri = Uri.parse(value)
            if (isLocalUri(uri) && seenUris.add(value)) {
                val file = if (uri.scheme.equals("file", ignoreCase = true)) {
                    uri.path?.let(::File)?.canonicalFile
                } else null
                val relative = file?.takeIf { it.startsWith(filesDir) }
                    ?.relativeTo(filesDir)?.invariantSeparatorsPath
                val path = relative?.takeIf { LocalDataArchive.isSafeTargetPath(it) &&
                    !it.split('/').any { part -> part.startsWith('.') } && !it.endsWith(".download")
                }
                if (path != null && file != null && file.isFile && file.length() > 0 &&
                    uri.path?.endsWith("/$path") == true && usedPaths.add(path)
                ) {
                    files += ResourceFile(value, path, file)
                } else if (path != null || file == null || file.startsWith(EXTERNAL_STORAGE)) {
                    val target = importedPath(uri)
                    val copied = stageExternal(uri, file, staging, checkActive)
                    if (copied != null && usedPaths.add(target)) files += ResourceFile(value, target, copied)
                }
            }
            value
        }
        return files
    }

    private fun stageExternal(uri: Uri, file: File?, staging: File, checkActive: () -> Unit): File? {
        val input = try {
            when {
                file != null -> file.takeIf(File::isFile)?.inputStream()
                uri.scheme.equals("file", ignoreCase = true) -> null
                uri.authority == "${context.packageName}.provider" -> null
                else -> context.contentResolver.openInputStream(uri)
            }
        } catch (error: FileNotFoundException) {
            Log.w(TAG, "Referenced backup resource is no longer available", error)
            null
        } catch (error: SecurityException) {
            Log.w(TAG, "Referenced backup resource is no longer readable", error)
            null
        } ?: return null
        return input.use { source ->
            LocalDataArchive.stageResource(source, staging, checkActive).takeIf { it.length() > 0 }
        }
    }

    fun rewrite(
        db: SupportSQLiteDatabase,
        manifest: LocalDataArchiveManifest,
        legacy: Boolean,
        checkActive: () -> Unit
    ) {
        val uriMap = manifest.resources.associate { resource ->
            val uri = Uri.parse(resource.sourceUri)
            if (!legacy) {
                require(isLocalUri(uri) && (resource.targetPath == importedPath(uri) ||
                    uri.scheme.equals("file", ignoreCase = true) &&
                    uri.path?.endsWith("/${resource.targetPath}") == true)
                ) { "备份资源与源 URI 不匹配：${resource.targetPath}" }
            }
            resource.sourceUri to Uri.fromFile(context.filesDir.resolve(resource.targetPath)).toString()
        }
        if (uriMap.isEmpty()) return

        val used = mutableSetOf<String>()
        db.beginTransaction()
        try {
            visitUris(db, legacy, checkActive) { uri ->
                uriMap[uri]?.also { used.add(uri) } ?: uri
            }
            require(legacy || used == uriMap.keys) { "备份包含未被数据库引用的资源" }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 同一套列及章节组件规则用于查找和改写，保留其他 JSON 字段及远程 URI。 */
    private fun visitUris(
        db: SupportSQLiteDatabase,
        legacy: Boolean,
        checkActive: () -> Unit,
        transform: (String) -> String
    ) {
        visitColumn(db, "book_information", "cover_uri", checkActive, transform = transform)
        visitColumn(db, "chapter_content", "content", checkActive) { value ->
            val content = Json.parseToJsonElement(value) as? JsonObject ?: return@visitColumn value
            val updated = cache.mapChapterImageUris(content) { uri ->
                val mapped = transform(uri)
                if (legacy && mapped == uri) cache.rewriteImportedUri(Uri.parse(uri)).toString() else mapped
            }
            if (updated === content) value else updated.toString()
        }
        val selection = if (legacy) "" else {
            " WHERE id IN (${READER_SETTING_IDS.joinToString(",") { "?" }})"
        }
        val args = if (legacy) emptyArray() else READER_SETTING_IDS.toTypedArray()
        visitColumn(db, "user_data", "value", checkActive, selection, args) { value ->
            val uri = (Json.parseToJsonElement(value) as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return@visitColumn value
            val updated = transform(uri)
            if (updated == uri) value else JsonPrimitive(updated).toString()
        }
    }

    private fun visitColumn(
        db: SupportSQLiteDatabase,
        table: String,
        column: String,
        checkActive: () -> Unit,
        selection: String = "",
        args: Array<out Any> = emptyArray(),
        transform: (String) -> String
    ) {
        db.query(SimpleSQLiteQuery("SELECT rowid, `$column` FROM `$table`$selection", args)).use { rows ->
            while (rows.moveToNext()) {
                checkActive()
                val original = rows.getString(1) ?: continue
                val updated = transform(original)
                if (updated != original) {
                    db.execSQL("UPDATE `$table` SET `$column` = ? WHERE rowid = ?", arrayOf<Any>(updated, rows.getLong(0)))
                }
            }
        }
    }

    private fun importedPath(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uri.toString().encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)
            ?.takeIf { it.matches(EXTENSION) } ?: "bin"
        return "offline_content_images/imported/$digest.$extension"
    }

    private fun isLocalUri(uri: Uri): Boolean = uri.scheme?.lowercase(Locale.ROOT) in LOCAL_SCHEMES

    private companion object {
        const val TAG = "SQLiteBackupResources"
        val EXTERNAL_STORAGE = File("/storage")
        val LOCAL_SCHEMES = setOf("file", "content", "android.resource")
        val EXTENSION = Regex("[a-z0-9]{1,8}")
        val READER_SETTING_IDS = listOf(
            UserDataPath.Reader.FontUri.identifier().toString(),
            UserDataPath.Reader.BackgroundImageUri.identifier().toString(),
            UserDataPath.Reader.BackgroundDarkImageUri.identifier().toString()
        )
    }
}
