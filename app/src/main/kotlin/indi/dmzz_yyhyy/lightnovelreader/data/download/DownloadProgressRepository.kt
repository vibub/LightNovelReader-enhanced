package indi.dmzz_yyhyy.lightnovelreader.data.download

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshotFlow
import indi.dmzz_yyhyy.lightnovelreader.data.book.BookRepository
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceProvider
import indi.dmzz_yyhyy.lightnovelreader.utils.toLegacyCompatibleSourceId
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.CompletedDownload
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.userdata.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadItemSnapshot(
    val item: DownloadItem,
    val startTime: LocalDateTime,
    val progress: Float,
    val state: DownloadItemState,
    val writtenBytes: Long,
    val currentChapterTitle: String?,
    val waitingReason: String?,
    val errorMessage: String?
)

@Singleton
class DownloadProgressRepository @Inject constructor(
    private val userDataRepository: UserDataRepository,
    val bookRepository: BookRepository,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val webBookDataSourceProvider: WebBookDataSourceProvider
) {
    private data class DownloadItemKey(val type: DownloadType, val bookId: Identifier.Book)

    private val coroutineScope = CoroutineScope(Dispatchers.IO)
    private val observationJobs = mutableMapOf<DownloadItemKey, Job>()

    private fun completedDownloadData(source: Identifier.DataSource) =
        userDataRepository.userData(UserDataPath.CompletedDownloadBookList, source)

    private fun CompletedDownload.toItem(): DownloadItem? {
        val downloadType = DownloadType.entries.firstOrNull { it.name == type } ?: return null
        val source = bookRepository.findDataSourceForBook(bookId)?.id
        return MutableDownloadItem(
            type = downloadType,
            bookId = bookId,
            bookInformationFlow = bookRepository.getBookInformationFlow(bookId),
            sourceId = source?.toLegacyCompatibleSourceId() ?: 0,
            sourceKey = source?.toString().orEmpty()
        ).apply {
            progress = 1f
            state = DownloadItemState.COMPLETED
        }
    }
    private val _downloadItemList = mutableStateListOf<DownloadItem>()
    val downloadItemIdList: List<DownloadItem> get() = _downloadItemList.toList()
    val downloadItemListFlow: Flow<List<DownloadItemSnapshot>> = snapshotFlow {
        _downloadItemList.map { it.toSnapshot() }
    }

    init {
        coroutineScope.launch {
            val currentDataSource = webBookDataSourceProvider.value
            val completedBookList = completedDownloadData(currentDataSource.id).get().orEmpty()
                .mapNotNull { it.toItem() }
            val defaultSourceId = currentDataSource.id.toLegacyCompatibleSourceId()
            val defaultSourceKey = currentDataSource.id.toString()
            val persistedTasks = downloadTaskRepository.getAll().mapNotNull { task ->
                val state = runCatching { DownloadTaskStatus.valueOf(task.state) }.getOrNull()
                    ?: return@mapNotNull null
                val taskSourceKey = task.sourceKey.ifBlank {
                    defaultSourceKey.takeIf { task.sourceId == defaultSourceId }.orEmpty()
                }
                val itemState = when (state) {
                    DownloadTaskStatus.RUNNING -> DownloadItemState.RUNNING
                    DownloadTaskStatus.PAUSED -> DownloadItemState.PAUSED
                    DownloadTaskStatus.FAILED -> DownloadItemState.FAILED
                    DownloadTaskStatus.COMPLETED -> DownloadItemState.COMPLETED
                }
                MutableDownloadItem(
                    type = DownloadType.CACHE,
                    bookId = bookRepository.downloadBookId(task.bookId, taskSourceKey, task.sourceId),
                    bookInformationFlow = bookRepository.getBookInformationFlowForSource(
                        id = task.bookId,
                        sourceKey = taskSourceKey,
                        sourceId = task.sourceId
                    ),
                    sourceId = task.sourceId,
                    sourceKey = taskSourceKey
                ).apply {
                    progress = task.progress
                    this.state = itemState
                    writtenBytes = task.writtenBytes
                    currentChapterTitle = task.currentChapterTitle
                    waitingReason = task.waitingReason
                    errorMessage = task.errorMessage
                }
            }
            // 数据库中的任务状态是当前状态的权威来源，优先于已完成历史，避免旧记录覆盖重新开始的任务。
            _downloadItemList.addAll((persistedTasks + completedBookList).distinctBy { it.key() })
        }
    }

    /**
     * 预先登记缓存任务，使 WorkManager 仍在排队时下载管理页也能显示任务。
     * 此时不启动状态监听，真正开始执行后由 CacheBookWork 接管并登记监听。
     */
    fun addCacheItem(
        bookId: Identifier.Book,
        sourceId: Int,
        sourceKey: String
    ): DownloadItem {
        val downloadItem = MutableDownloadItem(
            type = DownloadType.CACHE,
            bookId = bookId,
            bookInformationFlow = bookRepository.getBookInformationFlow(bookId),
            sourceId = sourceId,
            sourceKey = sourceKey
        )
        val existing = _downloadItemList.firstOrNull { it.key() == downloadItem.key() }
        if (existing?.state == DownloadItemState.RUNNING) return existing
        addExportItem(downloadItem, observe = false)
        return downloadItem
    }

    fun addExportItem(downloadItem: DownloadItem) {
        addExportItem(downloadItem, observe = true)
    }

    private fun addExportItem(downloadItem: DownloadItem, observe: Boolean) {
        val itemKey = downloadItem.key()
        _downloadItemList
            .filter { it.key() == itemKey }
            .forEach { observationJobs.remove(it.key())?.cancel() }
        _downloadItemList.removeIf { it.key() == itemKey }
        _downloadItemList.add(downloadItem)
        if (!observe) return

        observationJobs[itemKey] = coroutineScope.launch {
            snapshotFlow { downloadItem.toSnapshot() }.collect { snapshot ->
                val progress = snapshot.progress
                val state = snapshot.state
                when {
                    progress >= 1f && state != DownloadItemState.PAUSED -> {
                        downloadItem.progress = 1f
                        downloadItem.state = DownloadItemState.COMPLETED
                        persistTask(downloadItem)
                        bookRepository.findDataSourceForBook(downloadItem.bookId)?.id?.let { source ->
                            val entry = CompletedDownload(downloadItem.type.name, downloadItem.bookId)
                            completedDownloadData(source).update { items ->
                                items.filterNot { it == entry } + entry
                            }
                        }
                        return@collect
                    }
                    progress < 0f && state != DownloadItemState.PAUSED -> {
                        downloadItem.state = DownloadItemState.FAILED
                        persistTask(downloadItem)
                    }
                    else -> persistTask(downloadItem)
                }
            }
        }
    }

    suspend fun persistState(downloadItem: DownloadItem, state: DownloadItemState) {
        downloadItem.state = state
        persistTask(downloadItem)
    }

    fun removeExportItem(downloadItem: DownloadItem) {
        observationJobs.remove(downloadItem.key())?.cancel()
        _downloadItemList.removeIf { it.key() == downloadItem.key() }
        if (downloadItem.type == DownloadType.CACHE) {
            coroutineScope.launch {
                downloadTaskRepository.clear(downloadItem.sourceId, downloadItem.bookId.id)
            }
        }
    }

    private fun DownloadItem.key() = DownloadItemKey(type, bookId)

    private fun DownloadItem.toSnapshot() = DownloadItemSnapshot(
        item = this,
        startTime = startTime,
        progress = progress,
        state = state,
        writtenBytes = writtenBytes,
        currentChapterTitle = currentChapterTitle,
        waitingReason = waitingReason,
        errorMessage = errorMessage
    )

    private suspend fun persistTask(downloadItem: DownloadItem) {
        if (downloadItem.type != DownloadType.CACHE) return
        val progress = downloadItem.progress.coerceIn(0f, 1f)
        downloadTaskRepository.updateItemState(
            sourceId = downloadItem.sourceId,
            bookId = downloadItem.bookId.id,
            state = when (downloadItem.state) {
                DownloadItemState.RUNNING -> DownloadTaskStatus.RUNNING
                DownloadItemState.PAUSED -> DownloadTaskStatus.PAUSED
                DownloadItemState.FAILED -> DownloadTaskStatus.FAILED
                DownloadItemState.COMPLETED -> DownloadTaskStatus.COMPLETED
            },
            progress = progress,
            sourceKey = downloadItem.sourceKey,
            writtenBytes = downloadItem.writtenBytes,
            currentChapterTitle = downloadItem.currentChapterTitle,
            waitingReason = downloadItem.waitingReason,
            errorMessage = downloadItem.errorMessage
        )
    }
}
