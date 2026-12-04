package indi.dmzz_yyhyy.lightnovelreader.data.book

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.map
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.BuildConfig
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadState
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadStatus
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadSettingsRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadTaskRepository
import indi.dmzz_yyhyy.lightnovelreader.data.bookshelf.BookshelfRepository
import indi.dmzz_yyhyy.lightnovelreader.data.local.LocalBookDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.local.OfflineContentCache
import indi.dmzz_yyhyy.lightnovelreader.data.text.TextProcessingRepository
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceManager
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceProvider
import indi.dmzz_yyhyy.lightnovelreader.data.web.proxy.ProxyWebBookDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.work.CacheBookWork
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book.LinovelibChapterContentParser
import indi.dmzz_yyhyy.lightnovelreader.utils.convertOldId
import indi.dmzz_yyhyy.lightnovelreader.utils.toLegacyCompatibleSourceId
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.book.BookRepositoryApi
import io.nightfish.lightnovelreader.api.book.BookVolumes
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.UserReadingData
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.web.WebDataSourcePriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlin.time.Duration.Companion.seconds
import java.io.File
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

internal fun isUsableBookInformationData(
    id: String,
    title: String,
    hasCover: Boolean,
    subtitle: String,
    author: String,
    description: String,
    hasTags: Boolean,
    publishingHouse: String,
    wordCount: Int,
    lastUpdated: LocalDateTime,
    isComplete: Boolean
): Boolean = id.isNotBlank() && title.isNotBlank() && (
    hasCover ||
        subtitle.isNotBlank() ||
        author.isNotBlank() ||
        description.isNotBlank() ||
        hasTags ||
        publishingHouse.isNotBlank() ||
        wordCount > 0 ||
        lastUpdated != LocalDateTime.MIN ||
        isComplete
    )

internal fun isUsableBookInformation(bookInformation: BookInformation): Boolean =
    isUsableBookInformationData(
        id = bookInformation.id.id,
        title = bookInformation.title,
        hasCover = bookInformation.coverUri != Uri.EMPTY && bookInformation.coverUri.toString().isNotBlank(),
        subtitle = bookInformation.subtitle,
        author = bookInformation.author,
        description = bookInformation.description,
        hasTags = bookInformation.tags.isNotEmpty(),
        publishingHouse = bookInformation.publishingHouse,
        wordCount = bookInformation.wordCount.count,
        lastUpdated = bookInformation.lastUpdated,
        isComplete = bookInformation.isComplete
    )

internal fun isUsableBookVolumes(bookVolumes: BookVolumes): Boolean =
    bookVolumes.bookId.id.isNotBlank() && bookVolumes.volumes.any { volume ->
        volume.chapters.any { chapter -> chapter.id.id.isNotBlank() }
    }

internal fun isUsableChapterContent(chapterContent: ChapterContent): Boolean =
    chapterContent.id.id.isNotBlank() &&
        // 旧版可能把 Linovelib 解析提示当作正文写入缓存，不能再把它当成离线可读内容。
        LinovelibChapterContentParser.WARNING_KEY !in chapterContent.content &&
        (chapterContent.content["components"] as? JsonArray)?.isNotEmpty() == true

internal fun <T, E> shouldEmitRemoteResult(
    hasUsableLocal: Boolean,
    remote: Result<T, E>
): Boolean = !hasUsableLocal || remote.isOk

internal fun <T, E> preserveLocalFallback(
    local: T?,
    remote: Flow<Result<T, E>>
): Flow<Result<T, E>> = flow {
    local?.let { emit(Ok(it)) }
    remote.collect { result ->
        if (shouldEmitRemoteResult(local != null, result)) emit(result)
    }
}.distinctUntilChanged()

internal fun shouldRequestRemoteChapter(
    hasUsableLocal: Boolean,
    wasRecentlyFetched: Boolean
): Boolean = !hasUsableLocal || !wasRecentlyFetched

internal fun retryChapterIds(
    chapterIds: List<String>,
    states: Map<String, ChapterDownloadState>,
    queueAll: Boolean
): List<String> = chapterIds
    .map(String::trim)
    .filter(String::isNotBlank)
    .distinct()
    .filter { chapterId ->
        val status = states[chapterId]?.status
        status in setOf(
            ChapterDownloadStatus.NOT_DOWNLOADED,
            ChapterDownloadStatus.PARTIAL,
            ChapterDownloadStatus.FAILED
        ) || (queueAll && status != ChapterDownloadStatus.COMPLETED)
    }

@Singleton
class BookRepository @Inject constructor(
    private val webBookDataSourceProvider: WebBookDataSourceProvider,
    private val webBookDataSourceManager: WebBookDataSourceManager,
    private val localBookDataSource: LocalBookDataSource,
    private val chapterDownloadRepository: ChapterDownloadRepository,
    private val offlineContentCache: OfflineContentCache,
    private val bookshelfRepository: BookshelfRepository,
    private val textProcessingRepository: TextProcessingRepository,
    private val downloadSettingsRepository: DownloadSettingsRepository,
    private val downloadTaskRepository: DownloadTaskRepository,
    private val workManager: WorkManager,
    @param:ApplicationContext private val context: Context
) : BookRepositoryApi {
    companion object {
        private const val TAG = "BookRepository"
        private const val CHAPTER_REMOTE_REFRESH_TTL_MILLIS = 10 * 60 * 1000L
        private val CHAPTER_REMOTE_TIMEOUT = 60.seconds
    }

    private val chapterRefreshLock = Any()
    private val recentChapterRemoteFetches = mutableMapOf<String, Long>()
    private val webBookDataSource get() = webBookDataSourceProvider.value

    override fun getBookInformationFlow(
        id: Identifier.Book,
        priority: WebDataSourcePriority
    ): Flow<Result<BookInformation, WebRequestError>> = flow {
        val dataSource = findDataSourceForBook(id)
        val local = localBookDataSource.getBookInformation(id)
            ?.takeIf(::isUsableBookInformation)
        local?.let { emit(Ok(it)) }
        if (BuildConfig.BENCHMARK && local != null) return@flow
        val remote = (dataSource?.getBookInformation(id, priority) ?: unavailableDataSource(id))
            .onOk { remote ->
                val cachedCover = local?.coverUri?.takeIf { uri ->
                    uri.scheme.equals("file", ignoreCase = true) &&
                        uri.path?.let(::File)?.isFile == true
                }
                localBookDataSource.updateBookInformation(
                    cachedCover?.let { remote.copy(coverUri = it) } ?: remote
                )
                val bookshelfBookMetadata = bookshelfRepository.getBookshelfBookMetadata(remote.id) ?: return@onOk
                if (bookshelfBookMetadata.lastUpdate.isBefore(remote.lastUpdated))
                    bookshelfBookMetadata.bookShelfIds.forEach {
                        bookshelfRepository.updateBookshelfBookMetadataLastUpdateTime(
                            remote.id,
                            remote.lastUpdated
                        )
                        bookshelfRepository.addUpdatedBooksIntoBookShelf(it, id)
                    }
            }.onErr {
                Log.e(TAG, "Failed to request web data (title=${it.title}, message=${it.message})")
                it.throwable?.printStackTrace()
            }
        if (shouldEmitRemoteResult(local != null, remote)) emit(remote)
    }.map { result ->
        result.map {
            textProcessingRepository.processBookInformation { it }
        }
    }

    /** 仅向与书籍命名空间匹配的数据源发起请求。 */
    internal fun findDataSourceForBook(bookId: Identifier.Book): ProxyWebBookDataSource? {
        val current = webBookDataSource
        if (bookId.namespace == current.id.sourceNamespace) return current
        val source = webBookDataSourceManager.webDataSourceItems.firstOrNull {
            it.id.sourceNamespace == bookId.namespace
        } ?: return null
        return webBookDataSourceManager.getWebDataSourceProvider(source.id)
    }

    /** 旧版下载任务存储站点原始 ID，由任务中的来源信息还原完整标识符。 */
    internal fun downloadBookId(bookId: String, sourceKey: String?, sourceId: Int?): Identifier.Book {
        val source = sourceKey?.takeIf(String::isNotBlank)?.let { runCatching { it.convertOldId() }.getOrNull() }
            ?: sourceId?.let { webBookDataSourceManager.getWebDataSourceProvider(it)?.id }
            ?: webBookDataSource.id.takeIf { sourceId == null || it.toLegacyCompatibleSourceId() == sourceId }
        return Identifier.Book(source?.sourceNamespace ?: "legacy-download.$sourceId", bookId)
    }

    fun getBookInformationFlowForSource(
        id: String,
        sourceKey: String,
        sourceId: Int? = null,
        priority: WebDataSourcePriority = WebDataSourcePriority.Default
    ): Flow<Result<BookInformation, WebRequestError>> =
        getBookInformationFlow(downloadBookId(id, sourceKey, sourceId), priority)

    private fun unavailableDataSource(id: Identifier): Result<Nothing, WebRequestError> {
        Log.w(TAG, "No registered data source for $id")
        return Err(WebRequestError(
            title = context.getString(R.string.load_failed),
            message = context.getString(R.string.current_web_data_source_not_founded)
        ))
    }

    private fun resolveWebBookDataSource(
        sourceKey: String?,
        sourceId: Int? = null
    ): ProxyWebBookDataSource? {
        val current = webBookDataSource
        val currentSourceId = current.id.toLegacyCompatibleSourceId()
        val requested = sourceKey?.takeIf(String::isNotBlank)?.let { runCatching { it.convertOldId() }.getOrNull() }
        val dataSourceByKey = when {
            requested != null && requested == current.id -> current
            requested != null -> webBookDataSourceManager.getWebDataSourceProvider(requested)
            else -> null
        }
        val dataSource = when {
            sourceId == null -> if (requested == null) current else dataSourceByKey
            dataSourceByKey?.id?.toLegacyCompatibleSourceId() == sourceId -> dataSourceByKey
            sourceId == currentSourceId -> current
            else -> webBookDataSourceManager.getWebDataSourceProvider(sourceId)
        }
        return dataSource
    }

    internal suspend fun getLocalBookshelfBookInformation(
        ids: List<Identifier.Book>
    ): Map<Identifier.Book, BookInformation> = localBookDataSource.getBookInformationByIds(ids)
        .mapValues { (_, bookInformation) ->
            textProcessingRepository.processBookInformation { bookInformation }
        }

    internal fun getBookshelfBookInformationFlow(
        id: Identifier.Book,
        priority: WebDataSourcePriority = WebDataSourcePriority.Default
    ): Flow<Result<BookInformation, WebRequestError>> = flow {
        val local = localBookDataSource.getBookInformation(id)?.let { bookInformation ->
            textProcessingRepository.processBookInformation { bookInformation }
        }
        emitAll(
            preserveLocalFallback(
                local = local,
                remote = getBookInformationFlow(id, priority)
            )
        )
    }

    override fun getBookVolumesFlow(
        id: Identifier.Book,
        priority: WebDataSourcePriority
    ): Flow<Result<BookVolumes, WebRequestError>> = flow {
        val dataSource = findDataSourceForBook(id)
        val local = localBookDataSource.getBookVolumes(id)
            ?.takeIf(::isUsableBookVolumes)
        local?.let { emit(Ok(it)) }
        if (BuildConfig.BENCHMARK && local != null) return@flow
        val remote = (dataSource?.getBookVolumes(id, priority) ?: unavailableDataSource(id))
            .onOk { remote ->
                localBookDataSource.updateBookVolumes(remote)
            }.onErr {
                Log.e(TAG, "Failed to request web data (title=${it.title}, message=${it.message})")
                it.throwable?.printStackTrace()
            }
        if (shouldEmitRemoteResult(local != null, remote)) emit(remote)
    }.map { result ->
        result.map {
            textProcessingRepository.processBookVolumes { it }
        }
    }

    override fun getChapterContentFlow(
        chapterId: Identifier.Chapter,
        bookId: Identifier.Book,
        priority: WebDataSourcePriority
    ): Flow<Result<ChapterContent, WebRequestError>> = flow {
        val dataSource = findDataSourceForBook(bookId)
        val sourceId = dataSource?.id?.toLegacyCompatibleSourceId()
        if (chapterId.namespace != bookId.namespace) {
            emit(unavailableDataSource(bookId))
            return@flow
        }
        chapterDownloadRepository.migrateLegacyCachedChapters(bookId, listOf(chapterId))
        val local = localBookDataSource.getChapterContent(bookId, chapterId)
            ?.takeIf(::isUsableChapterContent)
        local?.let { emit(Ok(it)) }
        if (BuildConfig.BENCHMARK && local != null) return@flow
        if (dataSource == null || sourceId == null) {
            if (local == null) emit(unavailableDataSource(bookId))
            return@flow
        }
        if (local != null && chapterDownloadRepository.isOfflineReady(sourceId, bookId, chapterId)) {
            return@flow
        }
        if (!shouldRequestRemoteChapter(local != null, isChapterRecentlyFetched(sourceId, bookId, chapterId))) {
            return@flow
        }
        // 远程章节调用需要保证有界：代理合并层或数据源挂起时，超时兜底确保流必然产出终态，
        // 避免阅读器对无缓存章节永久显示加载。
        val remote = try {
            withTimeoutOrNull(CHAPTER_REMOTE_TIMEOUT) {
                dataSource.getChapterContent(chapterId, bookId, priority)
            }
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) throw throwable
            Err(
                WebRequestError(
                    title = "章节加载失败",
                    message = "无法获取章节 $chapterId",
                    throwable = throwable
                )
            )
        } ?: Err(
            WebRequestError(
                title = "章节加载超时",
                message = "章节 $chapterId 加载超时，请重试"
            )
        )
        remote.onOk {
            localBookDataSource.updateChapterContent(bookId, it)
            markChapterRemoteFetched(sourceId, bookId, chapterId)
        }.onErr {
            Log.e(TAG, "Failed to request web data (title=${it.title}, message=${it.message})")
            it.throwable?.printStackTrace()
        }
        if (shouldEmitRemoteResult(local != null, remote)) emit(remote)
    }.map { result ->
        result.map {
            textProcessingRepository.processChapterContent(bookId) { it }
        }
    }

    override suspend fun preloadChapterContent(
        chapterId: Identifier.Chapter,
        bookId: Identifier.Book,
        priority: WebDataSourcePriority
    ) {
        val dataSource = findDataSourceForBook(bookId) ?: return
        if (chapterId.namespace != bookId.namespace) return
        val sourceId = dataSource.id.toLegacyCompatibleSourceId()
        chapterDownloadRepository.migrateLegacyCachedChapters(bookId, listOf(chapterId))
        val local = localBookDataSource.getChapterContent(bookId, chapterId)
            ?.takeIf(::isUsableChapterContent)
        if (local != null) return

        dataSource.getChapterContent(chapterId, bookId, priority)
            .onOk { remote ->
                localBookDataSource.updateChapterContent(bookId, remote)
                markChapterRemoteFetched(sourceId, bookId, chapterId)
            }.onErr {
                Log.e(TAG, "Failed to request web data (title=${it.title}, message=${it.message})")
                it.throwable?.printStackTrace()
            }
    }

    private fun markChapterRemoteFetched(sourceId: Int, bookId: Identifier.Book, chapterId: Identifier.Chapter) {
        synchronized(chapterRefreshLock) {
            recentChapterRemoteFetches[chapterRefreshKey(sourceId, bookId, chapterId)] =
                System.currentTimeMillis()
        }
    }

    private fun isChapterRecentlyFetched(sourceId: Int, bookId: Identifier.Book, chapterId: Identifier.Chapter): Boolean {
        val now = System.currentTimeMillis()
        synchronized(chapterRefreshLock) {
            val iterator = recentChapterRemoteFetches.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value > CHAPTER_REMOTE_REFRESH_TTL_MILLIS) {
                    iterator.remove()
                }
            }
            val lastFetchedAt = recentChapterRemoteFetches[
                chapterRefreshKey(sourceId, bookId, chapterId)
            ] ?: return false
            return now - lastFetchedAt <= CHAPTER_REMOTE_REFRESH_TTL_MILLIS
        }
    }

    private fun chapterRefreshKey(sourceId: Int, bookId: Identifier.Book, chapterId: Identifier.Chapter): String =
        "$sourceId/$bookId/$chapterId"

    override suspend fun getUserReadingData(bookId: Identifier.Book): UserReadingData =
        localBookDataSource.getUserReadingData(bookId)

    override fun getUserReadingDataFlow(bookId: Identifier.Book): Flow<UserReadingData> =
        localBookDataSource.getUserReadingDataFlow(bookId)

    override suspend fun getAllUserReadingData(): List<UserReadingData> =
        localBookDataSource.getAllUserReadingData()

    override suspend fun updateUserReadingData(
        id: Identifier.Book,
        update: (UserReadingData) -> UserReadingData
    ) {
        localBookDataSource.updateUserReadingData(id, update)
    }

    /** 观察按数据源和书籍串联的 unique work，始终取当前未完成的 WorkInfo。 */
    fun isCacheBookWorkFlow(sourceId: Int, bookId: String) =
        workManager.getWorkInfosForUniqueWorkFlow(CacheBookWork.ofId(sourceId, bookId))
            .map { workInfos ->
                workInfos.firstOrNull { !it.state.isFinished } ?: workInfos.firstOrNull()
            }

    suspend fun cacheBook(
        bookId: Identifier.Book,
        chapterIds: List<Identifier.Chapter>? = null,
        forceRefresh: Boolean = false,
        onTaskRegistered: (() -> Unit)? = null
    ): OneTimeWorkRequest? {
        val source = findDataSourceForBook(bookId) ?: return null
        val sourceId = source.id.toLegacyCompatibleSourceId()
        val localBookVolumes = localBookDataSource.getBookVolumes(bookId)
        val selectedChapterIds = chapterIds
            ?.filter { it.namespace == bookId.namespace }
            ?.distinct()
        val chaptersToQueue = selectedChapterIds ?: localBookVolumes
            ?.volumes
            ?.flatMap { it.chapters }
            ?.map { it.id }
        val queuedChapterIds = if (!chaptersToQueue.isNullOrEmpty()) {
            chapterDownloadRepository.migrateLegacyCachedChapters(bookId, chaptersToQueue)
            chapterDownloadRepository.queue(
                sourceId = sourceId,
                bookId = bookId,
                chapterIds = chaptersToQueue,
                forceRefresh = forceRefresh
            )
        } else {
            emptyList()
        }
        val canDeferQueueToWorker = selectedChapterIds == null && localBookVolumes == null
        if (queuedChapterIds.isEmpty() && !canDeferQueueToWorker) return null

        return enqueueCacheWork(
            bookId = bookId.id,
            sourceKey = source.id.toString(),
            sourceId = sourceId,
            queueAll = canDeferQueueToWorker,
            onTaskRegistered = onTaskRegistered
        )
    }

    suspend fun resumeCachedBook(
        bookId: String,
        sourceId: Int? = null,
        sourceKey: String? = null
    ): OneTimeWorkRequest {
        val storedTask = sourceId?.let { downloadTaskRepository.get(it, bookId) }
        val requestedSourceKey = sourceKey?.takeIf(String::isNotBlank)
            ?: storedTask?.sourceKey?.takeIf(String::isNotBlank)
        val dataSource = resolveWebBookDataSource(requestedSourceKey, sourceId)
        val actualSourceId = dataSource?.id?.toLegacyCompatibleSourceId()
            ?: sourceId
            ?: requestedSourceKey?.convertOldId()?.toLegacyCompatibleSourceId()
            ?: webBookDataSource.id.toLegacyCompatibleSourceId()
        val actualSourceKey = dataSource?.id?.toString() ?: requestedSourceKey.orEmpty()
        downloadTaskRepository.resume(actualSourceId, bookId, actualSourceKey)
        return enqueueCacheWork(
            bookId = bookId,
            sourceKey = actualSourceKey,
            sourceId = actualSourceId,
            queueAll = storedTask?.queueAll ?: false
        )
    }

    suspend fun retryCachedBook(
        bookId: String,
        sourceId: Int? = null,
        sourceKey: String? = null
    ): OneTimeWorkRequest {
        val storedTask = sourceId?.let { downloadTaskRepository.get(it, bookId) }
        val requestedSourceKey = sourceKey?.takeIf(String::isNotBlank)
            ?: storedTask?.sourceKey?.takeIf(String::isNotBlank)
        val dataSource = resolveWebBookDataSource(requestedSourceKey, sourceId)
        val actualSourceId = dataSource?.id?.toLegacyCompatibleSourceId()
            ?: sourceId
            ?: requestedSourceKey?.convertOldId()?.toLegacyCompatibleSourceId()
            ?: webBookDataSource.id.toLegacyCompatibleSourceId()
        val actualSourceKey = dataSource?.id?.toString() ?: requestedSourceKey.orEmpty()
        val task = downloadTaskRepository.get(actualSourceId, bookId) ?: storedTask
        val scopedBookId = downloadBookId(bookId, actualSourceKey, actualSourceId)
        val chapterIds = if (dataSource == null) emptyList() else {
            localBookDataSource.getBookVolumes(scopedBookId)
                ?.volumes
                ?.flatMap { it.chapters }
                ?.map { it.id.id }
                .orEmpty()
        }
        if (chapterIds.isNotEmpty()) {
            val states = chapterDownloadRepository.getStates(actualSourceId, scopedBookId)
            val retryIds = retryChapterIds(
                chapterIds = chapterIds,
                states = states,
                queueAll = task?.queueAll == true
            )
            if (retryIds.isNotEmpty()) {
                chapterDownloadRepository.queue(
                    sourceId = actualSourceId,
                    bookId = scopedBookId,
                    chapterIds = retryIds.map { Identifier.Chapter(scopedBookId.namespace, it) },
                    forceRefresh = true
                )
            }
        }
        return enqueueCacheWork(
            bookId = bookId,
            sourceKey = actualSourceKey,
            sourceId = actualSourceId,
            queueAll = task?.queueAll == true
        )
    }

    private suspend fun enqueueCacheWork(
        bookId: String,
        sourceKey: String,
        sourceId: Int,
        queueAll: Boolean,
        onTaskRegistered: (() -> Unit)? = null
    ): OneTimeWorkRequest {
        val settings = downloadSettingsRepository.get()
        downloadTaskRepository.markRunning(
            sourceId = sourceId,
            bookId = bookId,
            sourceKey = sourceKey,
            queueAll = queueAll,
            constraintsKey = settings.constraintsKey
        )
        onTaskRegistered?.invoke()
        val workBookId = downloadBookId(bookId, sourceKey, sourceId)
        val workRequest = OneTimeWorkRequestBuilder<CacheBookWork>()
            .setConstraints(settings.constraints())
            .setInputData(
                workDataOf(
                    "bookId" to workBookId.toString(),
                    "sourceKey" to sourceKey,
                    "sourceId" to sourceId,
                    "queueAll" to queueAll
                )
            )
            .build()
        // 取消升级前的全局任务，避免它与新的源隔离任务同时写入缓存。
        workManager.cancelUniqueWork(CacheBookWork.ofId(bookId))
        // 同一本书再次选择章节时追加到现有任务，避免 KEEP 丢弃第二批 WorkRequest。
        // 当前 Worker 会在前一批结束后读取仍处于 QUEUED 的章节并继续处理。
        workManager.enqueueUniqueWork(
            CacheBookWork.ofId(sourceId, bookId),
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            workRequest
        )
        return workRequest
    }

    override suspend fun getIsBookCached(bookId: Identifier.Book): Boolean {
        val sourceId = findDataSourceForBook(bookId)?.id?.toLegacyCompatibleSourceId() ?: return false
        val bookVolumes = localBookDataSource.getBookVolumes(bookId) ?: return false
        val chapterIds = bookVolumes.volumes.flatMap { volume -> volume.chapters.map { it.id } }
        if (chapterIds.isEmpty()) return false
        chapterDownloadRepository.migrateLegacyCachedChapters(bookId, chapterIds)
        return chapterDownloadRepository.isBookFullyDownloaded(sourceId, bookId, chapterIds)
    }

    suspend fun clearCachedChapters(bookId: Identifier.Book, chapterIds: List<Identifier.Chapter>) {
        val source = findDataSourceForBook(bookId) ?: return
        clearCachedChapters(
            bookId.id,
            chapterIds.filter { it.namespace == bookId.namespace }.map { it.id },
            source.id.toLegacyCompatibleSourceId(),
            source.id.toString()
        )
    }

    suspend fun pauseCachedBook(
        bookId: String,
        sourceId: Int? = null,
        sourceKey: String? = null
    ) {
        val task = sourceId?.let { downloadTaskRepository.get(it, bookId) }
        val requestedSourceKey = sourceKey?.takeIf(String::isNotBlank)
            ?: task?.sourceKey?.takeIf(String::isNotBlank)
        val actualSourceId = resolveSourceId(sourceId, requestedSourceKey)
        chapterDownloadRepository.pause(actualSourceId, bookId)
        downloadTaskRepository.get(actualSourceId, bookId)?.let { currentTask ->
            downloadTaskRepository.markPaused(
                sourceId = actualSourceId,
                bookId = bookId,
                progress = currentTask.progress,
                total = currentTask.total,
                processed = currentTask.processed,
                sourceKey = requestedSourceKey ?: currentTask.sourceKey,
                writtenBytes = currentTask.writtenBytes,
                currentChapterId = currentTask.currentChapterId,
                currentChapterTitle = currentTask.currentChapterTitle,
                clearWaitingReason = true
            )
        }
    }

    suspend fun cancelCachedBook(
        bookId: String,
        sourceId: Int? = null,
        sourceKey: String? = null
    ) {
        val task = sourceId?.let { downloadTaskRepository.get(it, bookId) }
        val requestedSourceKey = sourceKey?.takeIf(String::isNotBlank)
            ?: task?.sourceKey?.takeIf(String::isNotBlank)
        val actualSourceId = resolveSourceId(sourceId, requestedSourceKey)
        chapterDownloadRepository.clearPending(actualSourceId, bookId)
        downloadTaskRepository.clear(actualSourceId, bookId)
    }

    suspend fun clearCachedChapters(
        bookId: String,
        chapterIds: List<String>,
        sourceId: Int? = null,
        sourceKey: String? = null
    ) {
        val ids = chapterIds.map(String::trim).filter(String::isNotBlank).distinct()
        if (ids.isEmpty()) return
        val actualSourceId = resolveSourceId(sourceId, sourceKey)
        val scopedBookId = downloadBookId(bookId, sourceKey, actualSourceId)
        localBookDataSource.deleteChapterContent(
            scopedBookId, ids.map { Identifier.Chapter(scopedBookId.namespace, it) }
        )
        chapterDownloadRepository.clearChapters(actualSourceId, bookId, ids)
        ids.forEach { chapterId ->
            offlineContentCache.deleteChapterImages(actualSourceId, bookId, chapterId)
        }
    }

    suspend fun clearCachedBook(bookId: Identifier.Book) {
        val source = findDataSourceForBook(bookId)?.id ?: return
        clearCachedBook(bookId.id, source.toLegacyCompatibleSourceId(), source.toString())
    }

    suspend fun clearCachedBook(
        bookId: String,
        sourceId: Int? = null,
        sourceKey: String? = null
    ) {
        val task = sourceId?.let { downloadTaskRepository.get(it, bookId) }
        val requestedSourceKey = sourceKey?.takeIf(String::isNotBlank)
            ?: task?.sourceKey?.takeIf(String::isNotBlank)
        val actualSourceId = resolveSourceId(sourceId, requestedSourceKey)
        val chapterIds = localBookDataSource.getBookVolumes(downloadBookId(bookId, requestedSourceKey, actualSourceId))
            ?.volumes
            ?.flatMap { it.chapters }
            ?.map { it.id.id }
            .orEmpty()
        clearCachedChapters(
            bookId = bookId,
            chapterIds = chapterIds,
            sourceId = actualSourceId,
            sourceKey = requestedSourceKey
        )
        chapterDownloadRepository.clearBook(actualSourceId, bookId)
        downloadTaskRepository.clear(actualSourceId, bookId)
        offlineContentCache.deleteBookImages(actualSourceId, bookId)
    }

    private fun resolveSourceId(sourceId: Int?, sourceKey: String?): Int =
        sourceId
            ?: resolveWebBookDataSource(sourceKey)?.id?.toLegacyCompatibleSourceId()
            ?: sourceKey?.takeIf(String::isNotBlank)?.convertOldId()
                ?.toLegacyCompatibleSourceId()
            ?: webBookDataSource.id.toLegacyCompatibleSourceId()

    override fun progressBookTagClick(tag: Identifier.Tag) =
        webBookDataSource.progressBookTagClick(tag)

    @Deprecated("Use progressBookTagClick(Identifier.Tag) instead")
    @Suppress("DEPRECATION")
    override fun progressBookTagClick(tag: String) =
        webBookDataSource.origin.progressBookTagClick(tag)
}
