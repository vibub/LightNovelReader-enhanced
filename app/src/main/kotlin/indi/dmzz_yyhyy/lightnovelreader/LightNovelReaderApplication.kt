package indi.dmzz_yyhyy.lightnovelreader

import android.app.Application
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadWorkScheduler
import indi.dmzz_yyhyy.lightnovelreader.data.local.LocalDataManager
import indi.dmzz_yyhyy.lightnovelreader.data.logging.LoggerRepository
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.PluginManager
import indi.dmzz_yyhyy.lightnovelreader.data.plugin.store.PluginUpdateCheckRepository
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.utils.analytics.MatomoAnalytics
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.potatoautoproxy.ProxyPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import javax.inject.Inject

@HiltAndroidApp
class LightNovelReaderApplication : Application(), Configuration.Provider {
    private val coroutineScope = CoroutineScope(Dispatchers.IO)
    @Inject
    lateinit var workerFactory: HiltWorkerFactory
    @Inject
    lateinit var loggerRepository: LoggerRepository
    @Inject
    lateinit var userDataRepository: UserDataRepository
    @Inject
    lateinit var pluginManager: PluginManager
    @Inject
    lateinit var pluginUpdateCheckRepository: PluginUpdateCheckRepository
    @Inject
    lateinit var downloadWorkScheduler: DownloadWorkScheduler
    @Inject
    lateinit var matomoAnalytics: MatomoAnalytics

    @Inject
    lateinit var localDataManager: LocalDataManager

    override val workManagerConfiguration: Configuration
        get() =
            Configuration.Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @ExperimentalSerializationApi
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            System.setProperty("kotlinx.coroutines.debug", "on")
        }
        // 进入界面前先迁移旧归档并加载插件，随后恢复持久化的下载队列。
        runBlocking {
            localDataManager.migrateSourceArchives()
            pluginManager.initAllPlugin()
        }
        downloadWorkScheduler.start()
        coroutineScope.launch(Dispatchers.IO) {
            matomoAnalytics.initialize()
            matomoAnalytics.trackAppLaunch()
            loggerRepository.startLogging()
            ProxyPool.enable =
                userDataRepository.userData(UserDataPath.Settings.Data.IsUseProxy)
                    .getOrDefault(false)
        }
    }
}
