package indi.dmzz_yyhyy.lightnovelreader.data.plugin

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.andThen
import com.github.michaelbull.result.get
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.runCatching
import dagger.hilt.android.qualifiers.ApplicationContext
import dalvik.system.PathClassLoader
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.injector.PluginInjector
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.install.InstallState
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.install.PluginInstallError
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.legacy.LegacyPluginEntry
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.legacy.LegacyPluginLoader
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.legacy.LegacyWebDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceManager
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibApi
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.wenku8.Wenku8Api
import indi.dmzz_yyhyy.lightnovelreader.ui.navigation.NavEntryScope
import indi.dmzz_yyhyy.lightnovelreader.utils.classLoader
import indi.dmzz_yyhyy.lightnovelreader.utils.getApkSignatures
import indi.dmzz_yyhyy.lightnovelreader.utils.isSignatureMatch
import io.nightfish.lightnovelreader.api.ApiCompat
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.plugin.LightNovelReaderPlugin
import io.nightfish.lightnovelreader.api.plugin.Plugin
import io.nightfish.lightnovelreader.api.plugin.PluginConstants
import io.nightfish.lightnovelreader.api.plugin.PluginContext
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.api.web.WebDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import java.io.File
import java.lang.annotation.IncompleteAnnotationException
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PluginManager @Inject constructor(
    @field:ApplicationContext private val appContext: Context,
    private val webBookDataSourceManager: WebBookDataSourceManager,
    private val pluginInjector: PluginInjector,
    userDataRepository: UserDataRepository,
    private val legacyPluginLoader: LegacyPluginLoader,
) {
    companion object {
        const val TAG = "PluginManager"
    }

    private val mutableAllPluginMetadataList = mutableStateListOf<PluginMetadata>()
    val allPluginList: List<PluginMetadata> get() = mutableAllPluginMetadataList
    private val mutableLoadedPluginMap = mutableMapOf<String, LightNovelReaderPlugin>()
    val loadedPluginMap: Map<String, LightNovelReaderPlugin> get() = mutableLoadedPluginMap
    private val mutableErrorPluginMap = mutableMapOf<String, String>()
    val errorPluginMap: Map<String, String> get() = mutableErrorPluginMap

    private val enabledPluginsUserData =
        userDataRepository.userData(UserDataPath.Plugin.EnabledPlugins)

    val pluginsDir: File = appContext.dataDir.resolve("plugins")
    val pluginsTempDir: File = appContext.cacheDir.resolve("plugins_tmp")
    var appPluginInfos: List<PluginAppInfo> = emptyList()
        private set

    private val onInitializedCallbacks = mutableListOf<() -> Unit>()
    fun addOnInitializedCallback(callback: () -> Unit) {
        onInitializedCallbacks += callback
    }

    fun getPluginDir(name: String): File = pluginsDir.resolve(name)
    fun getPluginDataDir(pluginDir: File) = pluginDir.resolve("data")
    fun getPluginFile(pluginDir: File): File = pluginDir.resolve("plugin")
    fun getPluginAssetDir(pluginDir: File): File = pluginDir.resolve("asset")
    fun getPluginLibsDir(pluginDir: File): File = pluginDir.resolve("libs")
    private fun getPluginInstallLock(pluginDir: File) = pluginDir.resolve("lock")
    private fun getPluginLoadError(pluginDir: File) = pluginDir.resolve("error")
    private fun getPluginMetadataFile(pluginDir: File): File = pluginDir.resolve("metadata.json")

    private fun deletePluginWithoutData(pluginDir: File) {
        pluginDir.listFiles {
            it.name != "data"
        }?.forEach {
            it.deleteRecursively()
        }
    }

    suspend fun unloadPlugin(packageName: String) {
        val instance = mutableLoadedPluginMap.remove(packageName)
        kotlin.runCatching { instance?.onUnload() }.onFailure {
            Log.e(TAG, "Plugin unload callback failed: $packageName", it)
        }
        webBookDataSourceManager.unloadWebDataSourcesFromClassLoader(packageName)
        val enabledPlugins = enabledPluginsUserData.getOrDefault(emptyList()).toMutableList()
        if (packageName in enabledPlugins) {
            enabledPlugins -= packageName
            enabledPluginsUserData.asynchronousSet(enabledPlugins)
        }
    }

    suspend fun initAllAppPlugin(): List<PluginAppInfo> {
        val intent = Intent(PluginConstants.DISCOVERY_ACTION)
        val receivers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.queryBroadcastReceivers(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            appContext.packageManager.queryBroadcastReceivers(intent, PackageManager.MATCH_ALL)
        }

        return receivers.mapNotNull { resolveInfo ->
            val appInfo = resolveInfo.activityInfo?.applicationInfo ?: return@mapNotNull null.also {
                Log.e(TAG, "failed to get app info")
            }
            if (appInfo.packageName == appContext.packageName) return@mapNotNull null

            val packageName = appInfo.packageName
            val apkPath = appInfo.sourceDir ?: return@mapNotNull null.also {
                Log.e(TAG, "failed to get apk file path")
            }

            val appLabel = runCatching { appInfo.loadLabel(appContext.packageManager).toString() }
                .getOrElse { packageName }

            val versionName = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.packageManager.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(0L)
                    ).versionName
                } else {
                    @Suppress("DEPRECATION")
                    appContext.packageManager.getPackageInfo(packageName, 0).versionName
                }
            }.get() ?: ""

            runCatching {
                val apkFile = File(apkPath)
                var error: InstallState.Error? = null
                installPlugin(apkFile).collect {
                    when (it) {
                        is InstallState.Error -> error = it
                        is InstallState.Completed -> Log.i(
                            TAG,
                            "App plugin successfully installed (package=$packageName)"
                        )

                        else -> {}
                    }
                }
                if (error != null) {
                    Log.e(TAG, "Failed to install app plugin")
                    error.result.printStackTrace()
                    return@mapNotNull null
                }
            }
            return@mapNotNull PluginAppInfo(
                packageName = packageName,
                name = appLabel,
                versionName = versionName
            )
        }
    }

    suspend fun initAllPlugin() {
        pluginsTempDir.deleteRecursively()
        webBookDataSourceManager.loadWebDataSourceFromClass(
            Wenku8Api::class.java,
            pluginInjector
        )
        webBookDataSourceManager.loadWebDataSourceFromClass(
            LinovelibApi::class.java,
            pluginInjector
        )
        appPluginInfos = initAllAppPlugin()
        val enabledPlugins = enabledPluginsUserData.getOrDefault(emptyList())
        val pluginDirs = pluginsDir.listFiles()
        if (pluginDirs != null) {
            for (dir in pluginDirs) {
                if (getPluginInstallLock(dir).exists()) continue
                val metadataFile = getPluginMetadataFile(dir)
                if (!metadataFile.exists()) {
                    Log.w(TAG, "metadata.json not found in ${dir.name}, skipping")
                    continue
                }
                mutableAllPluginMetadataList.removeAll {
                    it.packageName == dir.name
                }
                val metadata = try {
                    metadataFile.inputStream().use {
                        Json.decodeFromString<PluginMetadata>(it.readBytes().decodeToString())
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse metadata for ${dir.name}", e)
                    continue
                }.let { metadata ->
                    if (metadata.packageName in appPluginInfos.map { it.packageName }) {
                        metadata.copy(
                            source = PluginSource.InstalledApp
                        )
                    } else metadata
                }
                metadata.also(mutableAllPluginMetadataList::add)
                if (enabledPlugins.contains(dir.name) && metadata.isApiSupported) {
                    loadPlugin(dir.name).onErr {
                        Log.e(TAG, "failed to load plugin ${dir.name}")
                        it.printStackTrace()
                    }
                }
            }
        }
        onInitializedCallbacks.forEach { it() }
    }

    private fun extractAssetFromApk(apk: File, targetDir: File) = runCatching {
        ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.startsWith("assets/")) {
                    zip.getInputStream(entry).buffered().use { input ->
                        val out = targetDir.resolve(entry.name.removePrefix("assets/"))
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered().use { input.copyTo(it) }
                    }
                }
            }
        }
    }

    private fun extractLibFromApk(apk: File, targetDir: File) = runCatching {
        val tempDir = targetDir.resolve("temp").also { it.mkdir() }
        val packageInfo = appContext.packageManager.getPackageArchiveInfo(apk.path, 0)
        packageInfo?.applicationInfo?.let {
            ZipFile(apk.path).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (
                        entry.name.startsWith("lib/") &&
                        !entry.isDirectory &&
                        !entry.name.endsWith("libandroidx.graphics.path.so")
                    ) {
                        val out = tempDir.resolve(entry.name.removePrefix("lib/"))
                        out.parentFile?.mkdirs()
                        zip.getInputStream(entry).buffered().use { input ->
                            out.outputStream().buffered().use { input.copyTo(it) }
                        }
                    }
                }
            }
        }
        val abiList = Build.SUPPORTED_ABIS
        for (abi in abiList.reversed()) {
            val abiDir = tempDir.resolve(abi)
            if (!abiDir.exists()) continue
            abiDir.listFiles()?.forEach { file ->
                val outputFile = targetDir.resolve(file.name)
                outputFile.parentFile?.mkdirs()
                if (!outputFile.exists()) outputFile.createNewFile()
                outputFile.outputStream().buffered().use {
                    file.inputStream().buffered().copyTo(it)
                }
            }
        }
        tempDir.deleteRecursively()
        return@runCatching
    }

    fun installPlugin(
        plugin: File
    ): Flow<InstallState> = flow {
        emit(InstallState.Start.ParsePackageInfo)
        val packageInfo = appContext.packageManager.getPackageArchiveInfo(
            plugin.path,
            PackageManager.GET_META_DATA
        )
        if (packageInfo == null) {
            emit(InstallState.Error(Error("Failed to get package info from APK file: ${plugin.name}")))
            return@flow
        }
        val packageName = packageInfo.packageName

        emit(InstallState.Start.ParsePluginMetadata)
        val newPluginMetadata = readPluginEntry(plugin, packageInfo).onErr {
            emit(InstallState.Error(it))
            return@flow
        }.get()?.metadata ?: return@flow

        emit(InstallState.Start.CheckPluginInstallLegality)
        val pluginDir = getPluginDir(packageName)
        val lock = getPluginInstallLock(pluginDir)
        val metadataFile = getPluginMetadataFile(pluginDir)
        val currentPluginApk = getPluginFile(pluginDir)
        if (currentPluginApk.exists() && !lock.exists()) {
            runCatching {
                metadataFile
                    .inputStream()
                    .use {
                        Json.decodeFromString<PluginMetadata>(it.readBytes().decodeToString())
                    }
                    .also { println(it) }
            }.andThen { currentPluginMetadata ->
                if (newPluginMetadata.packageName in appPluginInfos.map { it.packageName }) {
                    return@andThen Err(PluginInstallError.AppPluginExist())
                }
                if (currentPluginMetadata.version > newPluginMetadata.version) {
                    return@andThen Err(PluginInstallError.CurrentPluginVersionTooHighError())
                }
                if (!isSignatureMatch(
                        getApkSignatures(currentPluginApk),
                        getApkSignatures(plugin)
                    )
                ) {
                    return@andThen Err(PluginInstallError.PluginSignatureNotMatchError())
                }
                return@andThen Ok(Unit)
            }.onErr {
                emit(InstallState.Error(it))
                return@flow
            }
        }

        emit(InstallState.Start.Clean)
        if (packageName in loadedPluginMap) {
            unloadPlugin(packageName)
        }

        emit(InstallState.Start.WritePluginMetadataToFile)
        runCatching {
            deletePluginWithoutData(pluginDir)
            pluginDir.mkdirs()
            lock.createNewFile()
        }.onErr {
            emit(InstallState.Error(it))
            return@flow
        }
        runCatching {
            getPluginMetadataFile(pluginDir)
                .outputStream()
                .use {
                    it.write(Json.encodeToString<PluginMetadata>(newPluginMetadata).toByteArray())
                }
        }.onErr {
            emit(InstallState.Error(it))
            return@flow
        }

        emit(InstallState.Start.CopyPlugin)
        extractLibFromApk(plugin, getPluginLibsDir(pluginDir))
            .onErr {
                emit(InstallState.Error(it))
                return@flow
            }
        extractAssetFromApk(plugin, getPluginAssetDir(pluginDir)).onErr {
            emit(InstallState.Error(it))
            return@flow
        }
        runCatching {
            val target = getPluginFile(pluginDir)
            plugin.inputStream().buffered().use { inputStream ->
                target.outputStream().buffered().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
        }.onErr {
            emit(InstallState.Error(it))
            return@flow
        }
        lock.delete()
        mutableAllPluginMetadataList.removeAll { it.packageName == packageName }
        mutableAllPluginMetadataList.add(newPluginMetadata)
        emit(InstallState.Completed(packageName))
    }
        .flowOn(Dispatchers.IO)

    fun markPluginError(packageName: String, message: String) {
        val pluginDir = getPluginDir(packageName)
            .also { it.mkdirs() }
        val error = getPluginLoadError(pluginDir)
        error.outputStream().buffered().use {
            it.write(message.toByteArray())
        }
        mutableErrorPluginMap[packageName] = message
    }

    fun getPluginError(packageName: String) {
        getPluginLoadError(getPluginDir(packageName))
    }

    suspend fun loadPlugin(
        pluginPackage: String
    ): Result<PluginMetadata, Throwable> {
        val pluginDir = getPluginDir(pluginPackage)
        val plugin = getPluginFile(pluginDir)
        val packageInfo = appContext.packageManager.getPackageArchiveInfo(
            plugin.absolutePath,
            PackageManager.GET_META_DATA
        )?.takeIf { it.packageName == pluginPackage } ?: run {
            val error = Error("Failed to get package info for plugin: $pluginPackage")
            Log.e(TAG, "loadPlugin($pluginPackage): ${error.message}", error)
            return Err(error)
        }
        return readPluginEntry(plugin, packageInfo, getPluginLibsDir(pluginDir).absolutePath).andThen { entry ->
            runCatching {
                val metadata = entry.metadata
                if (pluginPackage in mutableLoadedPluginMap) return@runCatching metadata
                mutableErrorPluginMap.remove(pluginPackage)
                validateNamespace(metadata)
                val classes = packageInfo.webDataSourceClassNames()
                val instance = if (entry.legacy != null) {
                    loadLegacyPlugin(entry.legacy, classes, metadata, pluginDir, plugin)
                } else {
                    loadModernPlugin(entry, classes, pluginDir, plugin)
                }
                mutableLoadedPluginMap[pluginPackage] = instance
                val index = mutableAllPluginMetadataList.indexOfFirst { it.packageName == pluginPackage }
                if (index >= 0) {
                    val previous = mutableAllPluginMetadataList[index]
                    mutableAllPluginMetadataList[index] = metadata.copy(source = previous.source)
                }
                metadata
            }
        }.onErr { error ->
            Log.e(
                TAG,
                "loadPlugin($pluginPackage) failed: ${error.message ?: error.toString()}",
                error
            )
            val messageRes = when (error) {
                is PluginInstallError -> R.string.plugin_api_incompatible
                else -> R.string.plugin_load_failed
            }
            markPluginError(pluginPackage, appContext.getString(messageRes))
        }
    }

    suspend fun deletePlugin(packageName: String) {
        unloadPlugin(packageName)
        getPluginDir(packageName).deleteRecursively()
        mutableAllPluginMetadataList.removeAll { it.packageName == packageName }
    }

    private data class PluginEntry(
        val metadata: PluginMetadata,
        val entryClass: Class<*>,
        val legacy: LegacyPluginEntry? = null,
    )

    private fun PackageInfo.webDataSourceClassNames() = applicationInfo?.metaData
        ?.getString("lnr_web_data_source")?.split(';').orEmpty().filter(String::isNotEmpty)

    private fun validateNamespace(metadata: PluginMetadata) {
        require(metadata.namespace != "lightnovelreader") { "The host namespace is reserved" }
        require(metadata.namespace.matches(Regex("[A-Za-z0-9_.-]+"))) { "Invalid plugin namespace" }
        require(mutableAllPluginMetadataList.none {
            it.packageName != metadata.packageName && it.namespace == metadata.namespace
        }) { "Plugin namespace is already in use" }
    }

    private fun loadModernPlugin(
        entry: PluginEntry,
        sourceClasses: List<String>,
        pluginDir: File,
        pluginFile: File,
    ): LightNovelReaderPlugin {
        val (metadata, clazz) = entry
        val context = PluginContext(metadata.packageName, metadata.namespace, getPluginDataDir(pluginDir),
            pluginFile, getPluginAssetDir(pluginDir))
        val loader = clazz.classLoader as PathClassLoader
        val instance = requireNotNull(pluginInjector.providePlugin(clazz, context)) {
            "Failed to create instance of plugin class: ${clazz.name}"
        }
        try {
            instance.onLoad()
            webBookDataSourceManager.loadWebDataSourcesFromClassLoader(
                loader, pluginInjector, metadata.packageName, metadata.namespace, sourceClasses,
            )
        } catch (failure: Throwable) {
            kotlin.runCatching { instance.onUnload() }.exceptionOrNull()?.let(failure::addSuppressed)
            kotlin.runCatching { webBookDataSourceManager.unloadWebDataSourcesFromClassLoader(metadata.packageName) }
                .exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        return instance
    }

    private fun loadLegacyPlugin(
        legacy: LegacyPluginEntry,
        sourceClasses: List<String>,
        metadata: PluginMetadata,
        pluginDir: File,
        pluginFile: File,
    ): LightNovelReaderPlugin {
        val services = legacyPluginLoader.services(metadata.packageName, getPluginDataDir(pluginDir),
            pluginFile, getPluginAssetDir(pluginDir))
        try {
            val loader = checkNotNull(legacy.pluginClass.classLoader)
            val classes = sourceClasses.map(loader::loadClass)
            val session = legacy.runtime.open(legacy.pluginClass, classes, services)
            try {
                session.onLoad()
                val sources = session.dataSources().map { dataSource ->
                    val adapter = LegacyWebDataSource(dataSource)
                    require(adapter.id.namespace == metadata.namespace) { "Datasource namespace must match plugin namespace" }
                    adapter to adapter.item
                }
                webBookDataSourceManager.registerLegacyPluginSources(metadata.packageName, sources)
            } catch (failure: Throwable) {
                kotlin.runCatching { session.onUnload() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
            return object : LightNovelReaderPlugin {
                // 不将旧版 Nav2 页面注册到宿主的 Nav3 导航图。
                override fun onUnload() {
                    try {
                        session.onUnload()
                    } finally {
                        services.close()
                    }
                }
            }
        } catch (failure: Throwable) {
            kotlin.runCatching { services.close() }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    private fun readPluginEntry(
        file: File,
        packageInfo: PackageInfo,
        librarySearchPath: String? = null
    ): Result<PluginEntry, Throwable> = runCatching {
        val manifest = packageInfo.applicationInfo?.metaData ?: throw PluginInstallError.MissingApiVersion()
        val manifestApi = if (manifest.containsKey("lnr_plugin_api_version")) {
            manifest.getInt("lnr_plugin_api_version", -1).also {
                if (it <= 0) throw PluginInstallError.MissingApiVersion()
                if (!ApiCompat.isSupported(it)) throw PluginInstallError.PluginNotSupport(it)
            }
        } else null
        val entryName = manifest.getString("lnr_plugin") ?: throw PluginInstallError.UnsupportedPluginAbi()
        val packageName = packageInfo.packageName
        if (file.canWrite() && !file.setReadOnly()) error("Failed to set read-only plugin file")
        val hasSignature = getApkSignatures(file)?.isNotEmpty() == true
        if (legacyPluginLoader.supports(file, packageName, entryName)) {
            check(hasSignature) { "The legacy plugin APK signature could not be verified" }
            val legacy = legacyPluginLoader.inspect(file, entryName, librarySearchPath)
            val info = legacy.runtime.inspect(legacy.pluginClass)
            checkApiVersion(manifestApi, info.apiVersion)
            return@runCatching PluginEntry(
                PluginMetadata(packageName, LegacyPluginLoader.NAMESPACE, info.name, info.version, info.versionName,
                    info.author, info.description, info.updateUrl, info.apiVersion, hasSignature),
                legacy.pluginClass,
                legacy,
            )
        }

        // 某些使用新 ABI 的 API 4 插件还没有整数清单项，需检查其入口与数据源签名。
        try {
            val loader = classLoader(file.absolutePath, librarySearchPath, javaClass.classLoader)
            val clazz = loader.loadClass(entryName)
            if (clazz.classLoader != loader || !LightNovelReaderPlugin::class.java.isAssignableFrom(clazz) ||
                clazz.declaredMethods.any { method ->
                    method.name == "onBuildNavHost" &&
                        method.parameterTypes.any { it.name == "androidx.navigation.NavGraphBuilder" }
                }
            ) throw PluginInstallError.UnsupportedPluginAbi()
            val annotation = clazz.getAnnotation(Plugin::class.java) ?: throw PluginInstallError.UnsupportedPluginAbi()
            checkApiVersion(manifestApi, annotation.apiVersion)
            val metadata = PluginMetadata.parse(annotation, packageName, hasSignature)
            for (name in packageInfo.webDataSourceClassNames()) {
                val source = loader.loadClass(name)
                if (source.classLoader != loader || !WebBookDataSource::class.java.isAssignableFrom(source) ||
                    source.getMethod("getId").returnType != Identifier.DataSource::class.java ||
                    source.getAnnotation(WebDataSource::class.java) == null
                ) throw PluginInstallError.UnsupportedPluginAbi()
            }
            PluginEntry(metadata, clazz)
        } catch (failure: IncompleteAnnotationException) {
            throw PluginInstallError.UnsupportedPluginAbi(failure)
        } catch (failure: LinkageError) {
            throw PluginInstallError.UnsupportedPluginAbi(failure)
        } catch (failure: ReflectiveOperationException) {
            throw PluginInstallError.UnsupportedPluginAbi(failure)
        }
    }

    private fun checkApiVersion(manifestApi: Int?, annotationApi: Int) {
        if (manifestApi != null && manifestApi != annotationApi) {
            throw PluginInstallError.InconsistentApiVersion(manifestApi, annotationApi)
        }
        if (!ApiCompat.isSupported(annotationApi)) throw PluginInstallError.PluginNotSupport(annotationApi)
    }

    @Composable
    fun PluginContent(packageName: String, paddingValues: PaddingValues) {
        loadedPluginMap[packageName]?.PageContent(paddingValues)
    }

    fun NavEntryScope.onBuildNavHost() {
        loadedPluginMap.values.forEach {
            with(it) {
                onBuildNavHost()
            }
        }
    }
}
