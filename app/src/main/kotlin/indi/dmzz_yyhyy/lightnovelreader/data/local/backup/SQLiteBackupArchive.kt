package indi.dmzz_yyhyy.lightnovelreader.data.local.backup

import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchive
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchive.readBytesLimited
import indi.dmzz_yyhyy.lightnovelreader.data.local.legacy.LocalDataArchiveManifest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object SQLiteBackupArchive {
    const val MANIFEST_ENTRY = "manifest.json"
    const val DATABASE_ENTRY = "database.sqlite"
    private const val DATABASE_ONLY_VERSION = 1
    private const val RESOURCE_CONTAINER_VERSION = 2
    private const val MAX_MANIFEST_SIZE = 16L * 1024L * 1024L

    @Serializable
    private data class Manifest(
        val containerVersion: Int,
        val selection: BackupSelection,
        val resourceManifest: LocalDataArchiveManifest? = null
    )

    data class StagedBackup(
        val database: File,
        val resourceManifest: LocalDataArchiveManifest? = null,
        val resourceDirectory: File? = null
    )

    fun write(
        output: OutputStream,
        database: File,
        selection: BackupSelection,
        resources: List<LocalDataArchive.ResourceFile>,
        checkActive: () -> Unit = {}
    ) {
        // 无资源时继续写 v1，保持这类备份可由原 SQLite 导入器读取。
        val resourceManifest = resources.takeIf { it.isNotEmpty() }
            ?.let { LocalDataArchive.describeResources(it, checkActive) }
        val manifest = Json.encodeToString(
            Manifest(
                containerVersion = if (resourceManifest == null) DATABASE_ONLY_VERSION else RESOURCE_CONTAINER_VERSION,
                selection = selection,
                resourceManifest = resourceManifest
            )
        ).encodeToByteArray()
        require(manifest.size.toLong() <= MAX_MANIFEST_SIZE) { "备份清单过大" }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(manifest)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(DATABASE_ENTRY))
            database.inputStream().use { it.copyDatabaseTo(zip, checkActive) }
            zip.closeEntry()
            if (resourceManifest != null) LocalDataArchive.writeResourceEntries(zip, resources, resourceManifest, checkActive)
        }
    }

    /** 调用方提供独立的空目录，并负责清理。 */
    fun read(input: InputStream, staging: File, checkActive: () -> Unit = {}): StagedBackup {
        val database = staging.resolve(DATABASE_ENTRY)
        var manifest: Manifest? = null
        val pending = mutableMapOf<String, File>()
        val seen = mutableSetOf<String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                checkActive()
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && seen.add(entry.name)) { "无效或重复的备份条目：${entry.name}" }
                when {
                    entry.name == MANIFEST_ENTRY -> {
                        val decoded = Json.decodeFromString<Manifest>(zip.readBytesLimited(MAX_MANIFEST_SIZE).decodeToString())
                        require(decoded.containerVersion in DATABASE_ONLY_VERSION..RESOURCE_CONTAINER_VERSION) {
                            "不支持的 SQLite 备份版本：${decoded.containerVersion}"
                        }
                        manifest = decoded
                    }
                    entry.name == DATABASE_ENTRY -> database.outputStream().use { zip.copyDatabaseTo(it, checkActive) }
                    entry.name.startsWith(LocalDataArchive.RESOURCE_PREFIX) -> {
                        require(manifest?.containerVersion != DATABASE_ONLY_VERSION) { "此备份版本不支持资源条目" }
                        pending[entry.name] = LocalDataArchive.stageResource(zip, staging, checkActive)
                    }
                    else -> error("未知备份条目：${entry.name}")
                }
                zip.closeEntry()
            }
        }
        val info = requireNotNull(manifest) { "缺少备份清单" }
        require(database.isFile) { "缺少备份数据库" }
        if (info.containerVersion == DATABASE_ONLY_VERSION) {
            require(info.resourceManifest == null && pending.isEmpty()) { "此备份版本不支持资源条目" }
            return StagedBackup(database)
        }
        val resources = requireNotNull(info.resourceManifest) { "缺少备份资源清单" }
        val resourceDirectory = staging.resolve("restored").apply { check(mkdir()) }
        LocalDataArchive.validateAndPlaceResources(resources, pending, resourceDirectory, checkActive)
        return StagedBackup(database, resources, resourceDirectory)
    }

    private fun InputStream.copyDatabaseTo(output: OutputStream, checkActive: () -> Unit) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            checkActive()
            val count = read(buffer)
            if (count < 0) return
            output.write(buffer, 0, count)
        }
    }
}
