package io.nightfish.lightnovelreader.legacy.runtime

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.image.ImagePostProcessingPipeline
import io.nightfish.lightnovelreader.api.image.ImageSize
import io.nightfish.lightnovelreader.api.image.ImageTransPostProcessingManagerApi
import io.nightfish.lightnovelreader.api.image.ImageTransformation
import io.nightfish.lightnovelreader.api.plugin.LightNovelReaderPlugin
import io.nightfish.lightnovelreader.api.plugin.Plugin
import io.nightfish.lightnovelreader.api.plugin.PluginContext
import io.nightfish.lightnovelreader.api.userdata.*
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.legacy.contract.*
import java.lang.reflect.Modifier

/** 只在旧 SDK 类加载器中实例化。 */
class PotatoLibRuntime : LegacyPluginRuntime {
    override fun inspect(pluginClass: Class<*>): LegacyPluginInfo {
        require(LightNovelReaderPlugin::class.java.isAssignableFrom(pluginClass))
        val plugin = requireNotNull(pluginClass.getAnnotation(Plugin::class.java))
        return with(plugin) { LegacyPluginInfo(name, version, versionName, author, description, updateUrl, apiVersion) }
    }

    override fun open(
        pluginClass: Class<*>,
        sourceClasses: List<Class<*>>,
        host: LegacyPluginHost,
    ): LegacyPluginSession {
        val dao = LegacySettings(host)
        val userData = LegacyUserDataRepository(dao)
        val services = mapOf(
            Context::class.java to host.context,
            PluginContext::class.java to PluginContext(host.packageName, host.dataDir, host.pluginFile, host.assetDir),
            UserDataDaoApi::class.java to dao,
            UserDataRepositoryApi::class.java to userData,
            ImageTransPostProcessingManagerApi::class.java to LegacyImageManager(host),
        )
        val plugin = instantiate(pluginClass.asSubclass(LightNovelReaderPlugin::class.java), services)
        return object : LegacyPluginSession {
            override fun onLoad() = plugin.onLoad()
            override fun onUnload() = plugin.onUnload()
            override fun dataSources() = sourceClasses.map { clazz ->
                adaptLegacyDataSource(instantiate(clazz.asSubclass(WebBookDataSource::class.java), services))
            }
        }
    }

    private fun <T> instantiate(clazz: Class<out T>, services: Map<Class<*>, Any>): T {
        val singleton = try {
            clazz.getField("INSTANCE").takeIf { Modifier.isStatic(it.modifiers) && it.type == clazz }
        } catch (_: NoSuchFieldException) {
            null
        }
        if (singleton != null) return clazz.cast(singleton.get(null))!!
        val constructor = clazz.constructors.sortedByDescending { it.parameterTypes.size }.firstOrNull { candidate ->
            candidate.parameterTypes.all(services::containsKey)
        } ?: error("Unsupported legacy plugin constructor: ${clazz.name}")
        return clazz.cast(constructor.newInstance(*constructor.parameterTypes.map(services::getValue).toTypedArray()))!!
    }
}

private class LegacySettings(private val host: LegacyPluginHost) : UserDataDaoApi {
    override suspend fun insert(path: String, group: String, type: String, value: String) = host.putSetting(path, value)
    override suspend fun get(path: String) = host.getSetting(path)
    override fun getFlow(path: String) = host.observeSetting(path)
    override suspend fun remove(path: String) = host.removeSetting(path)
}

private class LegacyUserDataRepository(private val dao: UserDataDaoApi) : UserDataRepositoryApi {
    override fun stringUserData(path: String) = StringUserData(path, dao)
    override fun floatUserData(path: String) = FloatUserData(path, dao)
    override fun intUserData(path: String) = IntUserData(path, dao)
    override fun booleanUserData(path: String) = BooleanUserData(path, dao)
    override fun intListUserData(path: String) = IntListUserData(path, dao)
    override fun stringListUserData(path: String) = StringListUserData(path, dao)
    override fun colorUserData(path: String) = ColorUserData(path, dao)
    override fun uriUserData(path: String) = UriUserData(path, dao)
    override suspend fun remove(path: String) = dao.remove(path)
}

private class LegacyImageManager(private val host: LegacyPluginHost) : ImageTransPostProcessingManagerApi {
    private val pipelines = mutableMapOf<Identifier, MutableMap<Identifier, ImageTransformation>>()

    override fun registerImagePostProcessPipeline(identifier: Identifier) {
        pipeline(identifier)
        pipelines.getOrPut(identifier, ::mutableMapOf)
    }

    override fun registerImageTransformation(
        pipeline: Identifier,
        transformationIdentifier: Identifier,
        transformation: ImageTransformation,
    ) {
        val hostPipeline = pipeline(pipeline)
        host.registerImageTransformation(hostPipeline, transformationIdentifier.toString(), object : LegacyImageTransformation {
            override fun cacheKey(uri: Uri) = transformation.getCacheKey(uri)
            override suspend fun transform(input: Bitmap, width: Int?, height: Int?, uri: Uri) =
                transformation.transform(input, ImageSize(width, height), uri)
        })
        pipelines.getOrPut(pipeline, ::mutableMapOf)[transformationIdentifier] = transformation
    }

    override fun getImageTransformations(pipeline: Identifier) = pipelines[pipeline]?.toList()

    override fun getImageTransformation(pipeline: Identifier, transformation: Identifier) = pipelines[pipeline]?.get(transformation)

    override fun unregisterTransformations(pipeline: Identifier, transformation: Identifier) {
        host.unregisterImageTransformation(pipeline(pipeline), transformation.toString())
        pipelines[pipeline]?.remove(transformation)
    }

    private fun pipeline(id: Identifier) = when (id) {
        ImagePostProcessingPipeline.bookCover -> LegacyImagePipeline.BOOK_COVER
        ImagePostProcessingPipeline.imageComponent -> LegacyImagePipeline.IMAGE_COMPONENT
        else -> error("Unsupported legacy image pipeline: $id")
    }
}
