package indi.dmzz_yyhyy.lightnovelreader.data.web

import dalvik.system.PathClassLoader
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.LightNovelReaderDatabase
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.DataSourceEntity
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.injector.PluginInjector
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.proxy.ProxyWebBookDataSource
import indi.dmzz_yyhyy.lightnovelreader.utils.ofId
import indi.dmzz_yyhyy.lightnovelreader.utils.toLegacyCompatibleSourceId
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.api.web.WebBookDataSourceManagerApi
import io.nightfish.lightnovelreader.api.web.WebDataSource
import io.nightfish.lightnovelreader.api.web.WebDataSourceItem
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebBookDataSourceManager @Inject constructor(
    private val database: LightNovelReaderDatabase,
    val userDataRepository: UserDataRepository
) : WebBookDataSourceManagerApi {
    private val _webDataSourceItems = mutableListOf<WebDataSourceItem>()
    private val webDataSourceItemListMap = mutableMapOf<String, List<WebDataSourceItem>>()
    val webDataSourceItems: List<WebDataSourceItem> get() = _webDataSourceItems

    private val mutableWebDataSourceProvider = MutableWebDataSourceProvider()
    private val webBookDataSources = mutableListOf<WebBookDataSource>()

    override fun registerWebDataSource(
        webBookDataSource: WebBookDataSource,
        webDataSourceItem: WebDataSourceItem
    ) {
        require(webDataSourceItem.id == webBookDataSource.id)
        if (_webDataSourceItems.any { it.id == webDataSourceItem.id }) return
        runBlocking { database.dataSourceDao().register(DataSourceEntity(webBookDataSource.id)) }
        _webDataSourceItems.add(webDataSourceItem)
        webBookDataSources.add(webBookDataSource)
        onWebDataSourceListChange()
    }

    override fun unregisterWebDataSource(webDataSourceId: Identifier.DataSource) {
        _webDataSourceItems.removeAll { it.id == webDataSourceId }
        webBookDataSources.removeAll { it.id == webDataSourceId }
        onWebDataSourceListChange()
    }

    override fun getWebDataSource(): WebBookDataSource = mutableWebDataSourceProvider.value.origin

    fun loadWebDataSourcesFromClassLoader(
        classLoader: PathClassLoader,
        injector: PluginInjector,
        packageName: String,
        namespace: String,
        webDataSourceClassNames: List<String>
    ) {
        val items = mutableListOf<WebDataSourceItem>()
        webDataSourceClassNames.forEach { className ->
            val clazz =
                runCatching { classLoader.loadClass(className) }.getOrNull() ?: return@forEach
            if (!WebBookDataSource::class.java.isAssignableFrom(clazz)) return@forEach
            val instance = injector.provide<WebBookDataSource>(clazz)
            if (instance is WebBookDataSource) {
                require(instance.id.namespace == namespace) { "Datasource namespace must match plugin namespace" }
                items.add(loadWebDataSourceClass(instance))
            }
        }
        webDataSourceItemListMap[packageName] = items
    }

    internal fun registerLegacyPluginSources(
        packageName: String,
        sources: List<Pair<WebBookDataSource, WebDataSourceItem>>,
    ) {
        val items = sources.map { it.second }
        val ids = items.map { it.id }.toSet()
        require(ids.size == items.size && _webDataSourceItems.none { it.id in ids }) {
            "Legacy data source ID is already registered"
        }
        webDataSourceItemListMap[packageName] = items
        try {
            sources.forEach { (source, item) -> registerWebDataSource(source, item) }
        } catch (failure: Throwable) {
            kotlin.runCatching { unloadWebDataSourcesFromClassLoader(packageName) }
                .exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    fun <T : WebBookDataSource> loadWebDataSourceFromClass(
        clazz: Class<T>,
        injector: PluginInjector
    ) {
        if (!WebBookDataSource::class.java.isAssignableFrom(clazz)) return
        val instance = injector.provide<WebBookDataSource>(clazz)
        if (instance is WebBookDataSource) {
            val item = loadWebDataSourceClass(instance)
            val packageName = clazz.`package`?.name ?: return
            if (webDataSourceItemListMap.contains(packageName)) {
                webDataSourceItemListMap[packageName] =
                    webDataSourceItemListMap[packageName]!! + listOf(item)
            } else {
                webDataSourceItemListMap[packageName] = listOf(item)
            }
        }
    }

    fun loadWebDataSourceClass(instance: WebBookDataSource): WebDataSourceItem {
        val info = instance.javaClass.getAnnotationsByType(WebDataSource::class.java)
        val item = WebDataSourceItem(
            instance.id,
            info.first().name,
            info.first().provider,
        )
        registerWebDataSource(instance, item)
        return item
    }

    fun unloadWebDataSourcesFromClassLoader(packageName: String) {
        webDataSourceItemListMap.remove(packageName)?.let { items ->
            val ids = items.map { it.id }.toSet()
            _webDataSourceItems.removeAll { it.id in ids }
            webBookDataSources.removeAll { it.id in ids }
            onWebDataSourceListChange()
        }
    }

    fun getWebDataSourceProvider(): WebBookDataSourceProvider {
        return mutableWebDataSourceProvider
    }

    /**
     * 为后台任务按已保存的数据源 ID 创建独立的代理链，避免切换当前数据源后读写到错误的源。
     */
    fun getWebDataSourceProvider(id: Identifier.DataSource): ProxyWebBookDataSource? =
        webBookDataSources.find { it.id == id }
            ?.also { it.onLoad() }
            ?.let(::createWebDataSourceProxy)

    /**
     * 按旧任务的整数源 ID 查找数据源；新任务优先使用完整的 [Identifier.DataSource]。
     */
    fun getWebDataSourceProvider(sourceId: Int): ProxyWebBookDataSource? =
        webBookDataSources.find { it.id.toLegacyCompatibleSourceId() == sourceId }
            ?.id
            ?.let { getWebDataSourceProvider(it) }

    fun onWebDataSourceListChange() = runBlocking {
        val webDataSourcesId = userDataRepository
            .userData(UserDataPath.Settings.Data.WebDataSourceId)
            .get()
            ?: "Wenku8".ofId(Identifier::DataSource)
        mutableWebDataSourceProvider.update(
            webBookDataSources
                .find { it.id == webDataSourcesId }
                .also {
                    it?.onLoad()
                } ?: NotFoundWebDataSource(webDataSourcesId)
        )
    }
}
