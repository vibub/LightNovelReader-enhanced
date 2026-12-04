package indi.dmzz_yyhyy.lightnovelreader.data.plugin.legacy

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.data.image.ImageTransPostProcessingManager
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.dao.UserDataDao
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.PluginClassLoader
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.image.ImagePostProcessingPipeline
import io.nightfish.lightnovelreader.api.image.ImageSize
import io.nightfish.lightnovelreader.api.image.ImageTransPostProcessingManagerApi
import io.nightfish.lightnovelreader.api.image.ImageTransformation
import io.nightfish.lightnovelreader.api.plugin.PluginScope
import io.nightfish.lightnovelreader.legacy.contract.LegacyImagePipeline
import io.nightfish.lightnovelreader.legacy.contract.LegacyImageTransformation
import io.nightfish.lightnovelreader.legacy.contract.LegacyPluginHost
import io.nightfish.lightnovelreader.legacy.contract.LegacyPluginRuntime
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LegacyPluginLoader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: UserDataDao,
    private val imageManager: ImageTransPostProcessingManager,
) {
    companion object {
        const val NAMESPACE = "potato_lib"
        private const val PACKAGE = "io.nightfish.potatolib"
        private const val ENTRY = "$PACKAGE.PotatoLibPlugin"
        // 只放行已经核对过完整 ABI 的旧 APK，不用包名或 API 版本推断旧版兼容性。
        private const val VERIFIED_APK = "a9905d93d72bc68ee3657fe10f51c13c9a7918d56d1f20ec6b8c208bd136221b"
        private const val RUNTIME_ASSET = "legacy-plugin-api4.jar"
        private const val RUNTIME_CLASS = "io.nightfish.lightnovelreader.legacy.runtime.PotatoLibRuntime"
    }

    private val runtimeFile by lazy {
        val bytes = context.assets.open(RUNTIME_ASSET).use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        val dir = context.codeCacheDir.resolve("legacy-plugins").also { it.mkdirs() }
        val target = dir.resolve("api4-$digest.jar")
        if (!target.isFile) {
            val temp = File.createTempFile("api4-", ".tmp", dir)
            try {
                temp.outputStream().use {
                    // Android 14+ 要求动态加载文件写入前标记为只读。
                    check(temp.setReadOnly()) { "Cannot protect the legacy plugin runtime" }
                    it.write(bytes)
                }
                check(temp.renameTo(target) || target.isFile) { "Cannot stage the legacy plugin runtime" }
            } finally {
                temp.delete()
            }
        }
        check(!target.canWrite()) { "Legacy plugin runtime is writable" }
        target
    }

    fun supports(file: File, packageName: String, entryName: String): Boolean {
        if (packageName != PACKAGE || entryName != ENTRY) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHexString() == VERIFIED_APK
    }

    internal fun inspect(file: File, entryName: String, librarySearchPath: String?): LegacyPluginEntry {
        // 旧 SDK 与旧 APK 共用一个 class loader；旧 API 及 Navigation 2 不能回落到宿主实现。
        val loader = PluginClassLoader(
            dexPath = "${runtimeFile.absolutePath}${File.pathSeparator}${file.absolutePath}",
            librarySearchPath = librarySearchPath,
            parent = javaClass.classLoader,
            // 旧 APK 自带脱糖库。时间不跨契约，优先使用旧 APK 内未被宿主 R8 裁剪的实现。
            sharedPrefixes = PluginClassLoader.DEFAULT_SHARED_PREFIXES.filterNot { it == "j$." },
            isolatedPrefixes = listOf("io.nightfish.lightnovelreader.api.", "androidx.navigation."),
            parentOnlyPrefixes = listOf("io.nightfish.lightnovelreader.legacy.contract.", "com.github.michaelbull.result."),
        )
        val runtime = loader.loadClass(RUNTIME_CLASS).asSubclass(LegacyPluginRuntime::class.java)
            .getDeclaredConstructor().newInstance()
        return LegacyPluginEntry(runtime, loader.loadClass(entryName))
    }

    internal fun services(packageName: String, dataDir: File, pluginFile: File, assetDir: File, scope: PluginScope) =
        LegacyPluginServices(context, settings, imageManager.scoped(scope), packageName, dataDir, pluginFile, assetDir)
}

internal data class LegacyPluginEntry(val runtime: LegacyPluginRuntime, val pluginClass: Class<*>)

internal class LegacyPluginServices(
    override val context: Context,
    private val settings: UserDataDao,
    private val images: ImageTransPostProcessingManagerApi,
    override val packageName: String,
    override val dataDir: File,
    override val pluginFile: File,
    override val assetDir: File,
) : LegacyPluginHost {
    private val registeredImages = mutableMapOf<Pair<Identifier.ImagePipeline, Identifier.ImageTransformation>, ImageTransformation>()

    private fun setting(path: String) = Identifier.SettingPath(LegacyPluginLoader.NAMESPACE, "legacy.$path")
    override suspend fun putSetting(path: String, value: String) = settings.insert(setting(path), Json.encodeToString(value))
    override suspend fun getSetting(path: String): String? = settings.get(setting(path))?.let { Json.decodeFromString<String>(it) }
    override fun observeSetting(path: String) = settings.getFlow(setting(path)).map { it?.let { Json.decodeFromString<String>(it) } }
    override suspend fun removeSetting(path: String) = settings.remove(setting(path))

    override fun registerImageTransformation(pipeline: LegacyImagePipeline, id: String, transform: LegacyImageTransformation) {
        val key = imageKey(pipeline, id)
        require(images.getImageTransformation(key.first, key.second).let { it == null || it === registeredImages[key] }) {
            "Image transformation is already registered: ${key.second}"
        }
        val adapter = object : ImageTransformation {
            override fun getCacheKey(uri: Uri) = transform.cacheKey(uri)
            override suspend fun transform(input: Bitmap, size: ImageSize, uri: Uri) =
                transform.transform(input, size.width, size.height, uri)
        }
        images.registerImageTransformation(key.first, key.second, adapter)
        registeredImages[key] = adapter
    }

    override fun unregisterImageTransformation(pipeline: LegacyImagePipeline, id: String) {
        unregister(imageKey(pipeline, id))
    }

    fun close() = registeredImages.keys.toList().forEach(::unregister)

    private fun unregister(key: Pair<Identifier.ImagePipeline, Identifier.ImageTransformation>) {
        registeredImages.remove(key) ?: return
        images.unregisterTransformations(key.first, key.second)
    }

    private fun imageKey(pipeline: LegacyImagePipeline, id: String) = when (pipeline) {
        LegacyImagePipeline.BOOK_COVER -> ImagePostProcessingPipeline.bookCover
        LegacyImagePipeline.IMAGE_COMPONENT -> ImagePostProcessingPipeline.imageComponent
    } to Identifier.ImageTransformation(LegacyPluginLoader.NAMESPACE, id)
}
