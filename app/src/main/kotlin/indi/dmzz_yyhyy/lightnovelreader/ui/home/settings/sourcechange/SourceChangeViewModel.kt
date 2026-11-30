package indi.dmzz_yyhyy.lightnovelreader.ui.home.settings.sourcechange

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadTaskRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadTaskStatus
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceManager
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceProvider
import indi.dmzz_yyhyy.lightnovelreader.data.work.CacheBookWork
import indi.dmzz_yyhyy.lightnovelreader.utils.restart
import indi.dmzz_yyhyy.lightnovelreader.utils.toLegacyCompatibleSourceId
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

@HiltViewModel
class SourceChangeViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    webBookDataSourceProvider: WebBookDataSourceProvider,
    private val userDataRepository: UserDataRepository,
    webBookDataSourceManager: WebBookDataSourceManager,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val workManager: WorkManager
) : ViewModel() {
    private val _uiState = MutableSourceChangeUiState().apply {
        currentSourceId = webBookDataSourceProvider.value.id
        webDataSourceItems = webBookDataSourceManager.webDataSourceItems
    }
    val uiState: SourceChangeUiState = _uiState

    fun changeWebSource(newWebDataSourceId: Identifier.DataSource) {
        val previousSourceId = _uiState.currentSourceId
        if (newWebDataSourceId == previousSourceId || _uiState.isProcessing) return
        _uiState.isProcessing = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    previousSourceId?.let { pauseDownloads(it.toLegacyCompatibleSourceId()) }
                    // 新版数据库按数据源隔离书籍，切源不需要导出或清空旧源的数据。
                    userDataRepository.userData(UserDataPath.Settings.Data.WebDataSourceId)
                        .set(newWebDataSourceId)
                }
                _uiState.currentSourceId = newWebDataSourceId
                restart(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SourceChangeViewModel", "Failed to change data source", e)
                Toast.makeText(appContext, R.string.settings_data_source_change_failed, Toast.LENGTH_LONG).show()
            } finally {
                _uiState.isProcessing = false
            }
        }
    }

    private suspend fun pauseDownloads(sourceId: Int) {
        val tasks = downloadTaskRepository.getAll().filter { task ->
            task.sourceId == sourceId && (task.state == DownloadTaskStatus.RUNNING.name ||
                task.state == DownloadTaskStatus.PAUSED.name)
        }
        val workNames = tasks.flatMap { task ->
            // 兼容尚未迁移到按数据源命名的任务。
            listOf(CacheBookWork.ofId(sourceId, task.bookId), CacheBookWork.ofId(task.bookId))
        }
        workNames.forEach { workManager.cancelUniqueWork(it) }
        withTimeoutOrNull(15.seconds) {
            workNames.forEach { name ->
                workManager.getWorkInfosForUniqueWorkFlow(name)
                    .first { infos -> infos.all { it.state.isFinished } }
            }
        }
        tasks.forEach { task ->
            val current = downloadTaskRepository.get(sourceId, task.bookId)
            if (current?.state == DownloadTaskStatus.RUNNING.name) {
                downloadTaskRepository.markPaused(
                    sourceId = sourceId,
                    bookId = current.bookId,
                    progress = current.progress,
                    total = current.total,
                    processed = current.processed,
                    sourceKey = current.sourceKey,
                    clearWaitingReason = true,
                    writtenBytes = current.writtenBytes,
                    currentChapterId = current.currentChapterId,
                    currentChapterTitle = current.currentChapterTitle
                )
            }
        }
    }
}
