package indi.dmzz_yyhyy.lightnovelreader.data.local.legacy

import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * .lnr 备份的 ZIP 容器读写工具。
 * data 条目始终排在第一个，以兼容旧版本只读取第一个条目的实现。
 */
object LocalDataArchive {
    const val DATA_ENTRY = "data"
    private const val MANIFEST_ENTRY = "manifest"
    internal const val RESOURCE_PREFIX = "resources/"
    internal const val MAX_ENTRY_SIZE = 512L * 1024L * 1024L

    data class ResourceFile(
        val sourceUri: String,
        val targetPath: String,
        val file: File
    )

    class ReadResult(
        val data: ByteArray,
        val manifest: LocalDataArchiveManifest?,
        val stagingDirectory: File
    )

    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun write(
        output: OutputStream,
        data: ByteArray,
        resources: List<ResourceFile>
    ) {
        require(data.size.toLong() <= MAX_ENTRY_SIZE) { "数据条目过大" }
        val manifest = describeResources(resources)
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(data)
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(json.encodeToString(LocalDataArchiveManifest.serializer(), manifest).encodeToByteArray())
            zip.closeEntry()

            writeResourceEntries(zip, resources, manifest)
        }
    }

    internal fun describeResources(
        resources: List<ResourceFile>,
        checkActive: () -> Unit = {}
    ): LocalDataArchiveManifest {
        require(resources.map { it.sourceUri }.distinct().size == resources.size) {
            "备份资源源 URI 重复"
        }
        require(resources.map { it.targetPath }.distinct().size == resources.size) {
            "备份资源目标路径重复"
        }
        val manifestResources = resources.map { resource ->
            require(isSafeTargetPath(resource.targetPath)) {
                "不安全的资源路径：${resource.targetPath}"
            }
            require(resource.file.isFile) { "资源文件不存在：${resource.file}" }
            val size = resource.file.length()
            require(size <= MAX_ENTRY_SIZE) { "资源条目过大：${resource.targetPath}" }
            val digest = resource.file.sha256(checkActive)
            val extension = resource.targetPath.substringAfterLast('.', "")
                .lowercase()
                .takeIf { it.matches(RESOURCE_EXTENSION) }
                ?: "bin"
            LocalDataArchiveManifest.Resource(
                sourceUri = resource.sourceUri,
                entryName = "$RESOURCE_PREFIX${sha256(resource.sourceUri + resource.targetPath)}.$extension",
                targetPath = resource.targetPath,
                sha256 = digest,
                size = size,
                mediaType = mediaType(extension),
                extension = extension
            )
        }
        return LocalDataArchiveManifest(resources = manifestResources)
    }

    internal fun writeResourceEntries(
        zip: ZipOutputStream,
        resources: List<ResourceFile>,
        manifest: LocalDataArchiveManifest,
        checkActive: () -> Unit = {}
    ) {
        resources.zip(manifest.resources).forEach { (resource, item) ->
            zip.putNextEntry(ZipEntry(item.entryName))
            val copied = resource.file.inputStream().use { input ->
                input.copyBounded(zip, item.size, checkActive)
            }
            check(copied.first == item.size && copied.second == item.sha256) {
                "备份资源在读取期间发生变化：${item.targetPath}"
            }
            zip.closeEntry()
        }
    }

    /**
     * 读取备份并将资源暂存到 stagingDirectory。调用方应在导入成功或失败后删除该目录。
     */
    fun read(
        input: InputStream,
        stagingDirectory: File = File.createTempFile(
            "lnr-import-",
            "",
            null
        ).apply {
            delete()
            mkdirs()
        }
    ): ReadResult {
        val bufferedInput = if (input.markSupported()) input else BufferedInputStream(input)
        bufferedInput.mark(4)
        val header = ByteArray(4)
        val headerSize = bufferedInput.read(header)
        bufferedInput.reset()
        if (!header.isZipHeader(headerSize)) {
            return ReadResult(
                data = bufferedInput.readBytesLimited(MAX_ENTRY_SIZE),
                manifest = null,
                stagingDirectory = stagingDirectory
            )
        }
        return readZip(bufferedInput, stagingDirectory)
    }

    private fun readZip(
        input: InputStream,
        stagingDirectory: File
    ): ReadResult {
        var data: ByteArray? = null
        var manifest: LocalDataArchiveManifest? = null
        val pendingResources = mutableMapOf<String, File>()
        val seenEntries = mutableSetOf<String>()

        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                if (entry.name.contains('\\') || entry.name.startsWith('/') ||
                    entry.name.split('/').any { it == ".." }
                ) {
                    throw IOException("备份条目路径不安全：${entry.name}")
                }
                if (!seenEntries.add(entry.name)) {
                    throw IOException("备份中存在重复条目：${entry.name}")
                }
                if (entry.size > MAX_ENTRY_SIZE) {
                    throw IOException("备份条目过大：${entry.name}")
                }
                when (entry.name) {
                    DATA_ENTRY -> data = zip.readBytesLimited(MAX_ENTRY_SIZE)
                    MANIFEST_ENTRY -> {
                        manifest = json.decodeFromString<LocalDataArchiveManifest>(
                            zip.readBytesLimited(MAX_ENTRY_SIZE).decodeToString()
                        )
                    }
                    else -> {
                        if (entry.name.startsWith(RESOURCE_PREFIX)) {
                            pendingResources[entry.name] = stageResource(zip, stagingDirectory)
                        }
                    }
                }
                zip.closeEntry()
            }
        }

        if (manifest != null) {
            validateAndPlaceResources(manifest, pendingResources, stagingDirectory)
        } else {
            pendingResources.values.forEach(File::delete)
        }

        return ReadResult(
            data = data ?: throw IOException("备份中缺少 data 条目"),
            manifest = manifest,
            stagingDirectory = stagingDirectory
        )
    }

    internal fun stageResource(
        input: InputStream,
        directory: File,
        checkActive: () -> Unit = {}
    ): File = File.createTempFile("resource-", ".tmp", directory).also { file ->
        file.outputStream().use { input.copyBounded(it, MAX_ENTRY_SIZE, checkActive, hash = false) }
    }

    internal fun validateAndPlaceResources(
        manifest: LocalDataArchiveManifest,
        pendingResources: Map<String, File>,
        stagingDirectory: File,
        checkActive: () -> Unit = {}
    ) {
        require(manifest.archiveVersion == LocalDataArchiveManifest.CURRENT_ARCHIVE_VERSION) {
            "不支持的备份资源版本：${manifest.archiveVersion}"
        }
        val entries = manifest.resources.associateBy { it.entryName }
        require(entries.keys == pendingResources.keys && entries.size == manifest.resources.size &&
            manifest.resources.distinctBy { it.targetPath }.size == entries.size &&
            manifest.resources.distinctBy { it.sourceUri }.size == entries.size
        ) { "备份资源与清单不一致或存在重复条目" }

        for ((name, resource) in entries) {
            checkActive()
            require(name.startsWith(RESOURCE_PREFIX) && isSafeTargetPath(resource.targetPath) &&
                resource.sourceUri.isNotBlank() && resource.size in 0..MAX_ENTRY_SIZE
            ) { "备份资源清单包含无效条目：$name" }
            val staged = pendingResources.getValue(name)
            require(staged.length() == resource.size && staged.sha256(checkActive) == resource.sha256) {
                "备份资源校验失败：$name"
            }
        }
        for ((name, resource) in entries) {
            val target = stagingDirectory.resolve(resource.targetPath)
            val staged = pendingResources.getValue(name)
            target.parentFile?.mkdirs()
            check(!target.exists() && staged.renameTo(target)) { "无法暂存备份资源：$name" }
        }
    }

    private fun ByteArray.isZipHeader(size: Int): Boolean = size >= 4 &&
        this[0] == 'P'.code.toByte() &&
        this[1] == 'K'.code.toByte() &&
        (this[2] == 0x03.toByte() && this[3] == 0x04.toByte() ||
            this[2] == 0x05.toByte() && this[3] == 0x06.toByte() ||
            this[2] == 0x07.toByte() && this[3] == 0x08.toByte())

    internal fun isSafeTargetPath(path: String): Boolean =
        path.split('/').none { it.isBlank() || it == "." || it == ".." } &&
            path.none { it == '\\' || it == ':' || it.isISOControl() } &&
            (path.startsWith("offline_content_images/") || path in USER_RESOURCE_NAMES ||
                path.matches(READER_RESOURCE_PATH))

    private fun mediaType(name: String): String = when (
        name.substringAfterLast('.', name).lowercase()
    ) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "svg", "svgz" -> "image/svg+xml"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        else -> "application/octet-stream"
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun File.sha256(checkActive: () -> Unit): String = inputStream().use { input ->
        checkNotNull(input.copyBounded(null, MAX_ENTRY_SIZE, checkActive).second)
    }

    internal fun InputStream.readBytesLimited(maxSize: Long): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        copyBounded(output, maxSize, hash = false)
        return output.toByteArray()
    }

    private fun InputStream.copyBounded(
        output: OutputStream?,
        maxSize: Long,
        checkActive: () -> Unit = {},
        hash: Boolean = true
    ): Pair<Long, String?> {
        val digest = if (hash) MessageDigest.getInstance("SHA-256") else null
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            checkActive()
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > maxSize) throw IOException("备份条目过大")
            output?.write(buffer, 0, count)
            digest?.update(buffer, 0, count)
        }
        return total to digest?.digest()?.joinToString("") { "%02x".format(it) }
    }

    private val RESOURCE_EXTENSION = Regex("[a-z0-9]{1,8}")
    private val READER_RESOURCE_PATH = Regex(
        "(?:fonts/|reader(?:Dark)?BackgroundImage-)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
    )
    private val USER_RESOURCE_NAMES = setOf(
        "readerTextFont",
        "readerBackgroundImage",
        "readerDarkBackgroundImage"
    )
}
