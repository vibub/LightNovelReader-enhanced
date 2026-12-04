package indi.dmzz_yyhyy.lightnovelreader.ui.book.detail

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.github.michaelbull.result.get
import com.github.michaelbull.result.onOk
import dagger.hilt.android.lifecycle.HiltViewModel
import indi.dmzz_yyhyy.lightnovelreader.data.book.BookRepository
import indi.dmzz_yyhyy.lightnovelreader.data.bookshelf.BookshelfRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadProgressRepository
import indi.dmzz_yyhyy.lightnovelreader.data.download.DownloadType
import indi.dmzz_yyhyy.lightnovelreader.data.statistics.StatsRepository
import indi.dmzz_yyhyy.lightnovelreader.data.storage.BookCacheRepository
import indi.dmzz_yyhyy.lightnovelreader.data.storage.LocalBookClearTarget
import indi.dmzz_yyhyy.lightnovelreader.data.tag.HostTagManager
import indi.dmzz_yyhyy.lightnovelreader.data.work.ExportBookToEPUBWork
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.sync.LinovelibBookmarkRepository
import indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager.toLocalBookItem
import indi.dmzz_yyhyy.lightnovelreader.utils.toLegacyCompatibleSourceId
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.book.UserReadingData
import io.nightfish.lightnovelreader.api.web.WebDataSourcePriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import javax.inject.Inject

internal fun UserReadingData.copyWithMarkedChaptersAsRead(
    chapterIds: Collection<Identifier.Chapter>,
    allChapterIds: List<Identifier.Chapter>
): UserReadingData {
    val validChapterIds = chapterIds.toSet().intersect(allChapterIds.toSet())
    if (validChapterIds.isEmpty()) return this

    val updatedCurrentProgress = currentChapterReadingProgressMap.toMutableMap()
    val updatedMaxProgress = maxChapterReadingProgressMap.toMutableMap()
    validChapterIds.forEach { chapterId ->
        updatedCurrentProgress[chapterId] = 1f
        updatedMaxProgress[chapterId] = 1f
    }
    val readingProgress = if (allChapterIds.isEmpty()) {
        readingProgress
    } else {
        (allChapterIds.sumOf { (updatedMaxProgress[it] ?: 0f).toDouble() } /
            allChapterIds.size).toFloat().coerceIn(0f, 1f)
    }

    return copy(
        readingProgress = readingProgress,
        currentChapterReadingProgressMap = updatedCurrentProgress,
        maxChapterReadingProgressMap = updatedMaxProgress
    )
}

@HiltViewModel
class DetailViewModel @Inject constructor(
    private val bookRepository: BookRepository,
    private val bookCacheRepository: BookCacheRepository,
    private val bookshelfRepository: BookshelfRepository,
    private val chapterDownloadRepository: ChapterDownloadRepository,
    private val downloadProgressRepository: DownloadProgressRepository,
    private val workManager: WorkManager,
    private val statsRepository: StatsRepository,
    private val linovelibBookmarkRepository: LinovelibBookmarkRepository,
    val tagManager: HostTagManager
) : ViewModel() {
    private val _uiState = MutableDetailUiState()
    var exportSettings = ExportSettings()
    val uiState: DetailUiState = _uiState

    var isInitialized by mutableStateOf(false)
        private set
    private var bookId: Identifier.Book? = null
    private var bookInformationJob: Job? = null
    private var bookVolumesJob: Job? = null

    fun init(bookId: Identifier.Book) {
        Log.d("DetailViewModel", "Init bookId = $bookId")
        if (isInitialized) return
        isInitialized = true
        this.bookId = bookId
        val sourceId = bookRepository.findDataSourceForBook(bookId)?.id?.toLegacyCompatibleSourceId()
        val isLinovelibSource = bookId.namespace == LinovelibConstants.SOURCE_ID.sourceNamespace
        _uiState.isLinovelibSource = isLinovelibSource
        requestBookInformation(bookId)
        requestBookVolumes(bookId)
        if (sourceId != null) viewModelScope.launch(Dispatchers.IO) {
            chapterDownloadRepository.getStatesFlow(sourceId, bookId).collect { states ->
                _uiState.chapterDownloadStates = states.mapKeys { (id, _) ->
                    Identifier.Chapter(bookId.namespace, id)
                }
            }
        }
        if (isLinovelibSource) {
            viewModelScope.launch(Dispatchers.IO) {
                linovelibBookmarkRepository.getBookmarkFlow(bookId.id).collect { bookmark ->
                    _uiState.bookmarkUiState = DetailBookmarkUiState(
                        chapterId = bookmark?.chapterId?.takeIf(String::isNotBlank)
                            ?.let { Identifier.Chapter(bookId.namespace, it) },
                        chapterTitle = bookmark?.chapterTitle.orEmpty(),
                        syncState = bookmark?.syncState.orEmpty()
                    )
                }
            }
        } else {
            _uiState.bookmarkUiState = DetailBookmarkUiState()
        }
        viewModelScope.launch(Dispatchers.IO) {
            bookRepository.getUserReadingDataFlow(bookId).collect {
                _uiState.userReadingData = it
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.isCached = bookRepository.getIsBookCached(bookId)
        }
        viewModelScope.launch(Dispatchers.IO) {
            bookshelfRepository.getBookshelfBookMetadataFlow(bookId).collect {
                _uiState.isInBookshelf = it != null
            }
        }
        viewModelScope.launch {
            snapshotFlow { downloadProgressRepository.downloadItemIdList }.collect {
                _uiState.downloadItem = downloadProgressRepository.downloadItemIdList.findLast {
                    it.bookId == bookId &&
                        it.sourceId == sourceId &&
                        it.type == DownloadType.CACHE
                }
            }
        }
    }

    fun retryBookInformation() {
        bookId?.let(::requestBookInformation)
    }

    fun retryBookVolumes() {
        bookId?.let(::requestBookVolumes)
    }

    private fun requestBookInformation(bookId: Identifier.Book) {
        bookInformationJob?.cancel()
        _uiState.bookInformation = null
        bookInformationJob = viewModelScope.launch(Dispatchers.IO) {
            bookRepository.getBookInformationFlow(bookId, WebDataSourcePriority.High)
                .collect { result ->
                    result.onOk {
                        val bookshelfBookMetadata =
                            bookshelfRepository.getBookshelfBookMetadata(bookId) ?: return@onOk
                        bookshelfBookMetadata.bookShelfIds.forEach { bookshelfId ->
                            bookshelfRepository.deleteBookFromBookshelfUpdatedBookIds(
                                bookshelfId,
                                bookId
                            )
                        }
                        bookshelfRepository.updateBookshelfBookMetadataLastUpdateTime(
                            bookId,
                            it.lastUpdated
                        )
                    }
                    _uiState.bookInformation = result
                }
        }
    }

    private fun requestBookVolumes(bookId: Identifier.Book) {
        bookVolumesJob?.cancel()
        _uiState.bookVolumes = null
        bookVolumesJob = viewModelScope.launch(Dispatchers.IO) {
            bookRepository.getBookVolumesFlow(bookId, WebDataSourcePriority.High).collect { result ->
                _uiState.bookVolumes = result
                result.onOk {
                    _uiState.isCached = bookRepository.getIsBookCached(bookId)
                }
            }
        }
    }

    suspend fun cacheBook(
        bookId: Identifier.Book,
        chapterIds: List<Identifier.Chapter>,
        forceRefresh: Boolean = false
    ): Flow<WorkInfo?> {
        val dataSource = bookRepository.findDataSourceForBook(bookId) ?: return emptyFlow()
        val sourceId = dataSource.id.toLegacyCompatibleSourceId()
        bookRepository.cacheBook(
            bookId = bookId,
            chapterIds = chapterIds,
            forceRefresh = forceRefresh,
            onTaskRegistered = {
                downloadProgressRepository.addCacheItem(
                    bookId = bookId,
                    sourceId = sourceId,
                    sourceKey = dataSource.id.toString()
                )
            }
        ) ?: return emptyFlow()
        val isCachedFlow = bookRepository.isCacheBookWorkFlow(sourceId, bookId.id)
        viewModelScope.launch(Dispatchers.IO) {
            isCachedFlow.collect { workInfo ->
                if (workInfo?.state?.isFinished == true) {
                    _uiState.isCached = bookRepository.getIsBookCached(bookId)
                }
            }
        }
        return isCachedFlow
    }

    internal suspend fun loadCacheDetails(bookId: Identifier.Book) = try {
        val details = bookCacheRepository.getDetails(bookId)
        details.usage.toLocalBookItem(
            bookInformationFlow = snapshotFlow { uiState.bookInformation }.filterNotNull(),
            chapterCount = details.chapterCount,
            volumeCount = details.volumeCount,
            readingRecordBytes = details.readingRecordBytes
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("DetailViewModel", "Failed to load book cache details", e)
        null
    }

    internal suspend fun clearBookCache(
        bookId: Identifier.Book,
        targets: List<LocalBookClearTarget>
    ): Int? = try {
        val count = bookCacheRepository.clear(bookId, targets)
        _uiState.isCached = bookRepository.getIsBookCached(bookId)
        count
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("DetailViewModel", "Failed to clear book cache", e)
        null
    }

    fun clearCachedChapters(bookId: Identifier.Book, chapterIds: List<Identifier.Chapter>) {
        viewModelScope.launch(Dispatchers.IO) {
            bookRepository.clearCachedChapters(bookId, chapterIds)
            _uiState.isCached = bookRepository.getIsBookCached(bookId)
        }
    }

    fun markChaptersAsRead(bookId: Identifier.Book, chapterIds: List<Identifier.Chapter>) {
        val allChapterIds = _uiState.bookVolumes?.get()?.volumes
            ?.flatMap { it.chapters }
            ?.map { it.id }
            ?: return
        val selectedChapterIds = chapterIds.toSet().intersect(allChapterIds.toSet())
        if (selectedChapterIds.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            bookRepository.updateUserReadingData(bookId) { userReadingData ->
                userReadingData.copyWithMarkedChaptersAsRead(
                    chapterIds = selectedChapterIds,
                    allChapterIds = allChapterIds
                ).copy(lastReadTime = LocalDateTime.now())
            }
            val readingData = bookRepository.getUserReadingData(bookId)
            if (readingData.readingProgress >= 1f) {
                statsRepository.markBookFinished(bookId)
            }
        }
    }

    fun onClickTag(tag: Identifier.Tag) =
        bookId?.let { bookRepository.findDataSourceForBook(it)?.progressBookTagClick(tag) }

    fun matchLinovelibBookmark(bookId: Identifier.Book, chapterId: Identifier.Chapter): Boolean {
        if (!_uiState.isLinovelibSource) return false
        val chapter = _uiState.bookVolumes?.get()?.volumes
            ?.asSequence()
            ?.flatMap { it.chapters.asSequence() }
            ?.firstOrNull { it.id == chapterId }
            ?: return false
        viewModelScope.launch(Dispatchers.IO) {
            linovelibBookmarkRepository.matchRemoteBookmarkManually(
                bookId = bookId.id,
                chapterId = chapter.id.id,
                chapterTitle = chapter.title
            )
        }
        return true
    }

    fun exportToEpub(uri: Uri, bookId: Identifier.Book, title: String): Flow<WorkInfo?> {
        val workRequest = OneTimeWorkRequestBuilder<ExportBookToEPUBWork>()
            .setInputData(
                workDataOf(
                    "bookId" to bookId.toString(),
                    "uri" to uri.toString(),
                    "title" to title,
                    "includeImages" to exportSettings.includeImages,
                    "exportType" to exportSettings.exportType.name,
                    "selectedVolume" to Json.encodeToString(
                        ListSerializer(Identifier.Volume.Serializer),
                        exportSettings.selectedVolumeIds.toList()
                    )
                )
            )
            .build()
        workManager.enqueueUniqueWork(
            ExportBookToEPUBWork.ofId(bookId),
            ExistingWorkPolicy.KEEP,
            workRequest
        )
        return workManager.getWorkInfoByIdFlow(workRequest.id)
    }
}
