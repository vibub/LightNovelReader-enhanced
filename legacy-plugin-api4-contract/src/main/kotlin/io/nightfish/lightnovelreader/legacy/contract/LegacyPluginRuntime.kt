package io.nightfish.lightnovelreader.legacy.contract

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.flow.Flow
import java.io.File

/** 由宿主加载的接口，签名不得引用任一版本的插件 API 类型。 */
interface LegacyPluginRuntime {
    fun inspect(pluginClass: Class<*>): LegacyPluginInfo
    fun open(
        pluginClass: Class<*>,
        sourceClasses: List<Class<*>>,
        host: LegacyPluginHost,
    ): LegacyPluginSession
}

data class LegacyPluginInfo(
    val name: String,
    val version: Int,
    val versionName: String,
    val author: String,
    val description: String,
    val updateUrl: String,
    val apiVersion: Int,
)

interface LegacyPluginSession {
    fun onLoad()
    fun onUnload()
    fun dataSources(): List<LegacyDataSource>
}

interface LegacyPluginHost {
    val context: Context
    val packageName: String
    val dataDir: File
    val pluginFile: File
    val assetDir: File

    suspend fun putSetting(path: String, value: String)
    suspend fun getSetting(path: String): String?
    fun observeSetting(path: String): Flow<String?>
    suspend fun removeSetting(path: String)

    fun registerImageTransformation(pipeline: LegacyImagePipeline, id: String, transform: LegacyImageTransformation)
    fun unregisterImageTransformation(pipeline: LegacyImagePipeline, id: String)
}

enum class LegacyImagePipeline { BOOK_COVER, IMAGE_COMPONENT }

interface LegacyImageTransformation {
    fun cacheKey(uri: Uri): String
    suspend fun transform(input: Bitmap, width: Int?, height: Int?, uri: Uri): Bitmap
}
