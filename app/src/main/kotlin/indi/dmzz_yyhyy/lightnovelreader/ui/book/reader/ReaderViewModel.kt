package indi.dmzz_yyhyy.lightnovelreader.ui.book.reader

import android.util.Log
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.get
import com.github.michaelbull.result.getError
import com.github.michaelbull.result.map
import com.github.michaelbull.result.onOk
import dagger.hilt.android.lifecycle.HiltViewModel
import indi.dmzz_yyhyy.lightnovelreader.data.book.BookRepository
import indi.dmzz_yyhyy.lightnovelreader.data.content.ContentComponentRepository
import indi.dmzz_yyhyy.lightnovelreader.data.statistics.ReadingStatsUpdate
import indi.dmzz_yyhyy.lightnovelreader.data.statistics.StatsRepository
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.ChapterContentUiState
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.UserReadingData
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.userdata.update
import io.nightfish.lightnovelreader.api.web.WebDataSourcePriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.scroll.prepareScrollChapter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.web.WebBookDataSourceProvider
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.linovelibUserMessage
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book.targetLinovelibChapterPageId
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.comment.LinovelibChapterCommentRepository
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.sync.LinovelibBookmarkRepository
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.sync.LinovelibRemoteBookmarkResult
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.sync.LinovelibSyncRepository
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.scroll.ScrollReadingAnchor
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.scroll.decodeScrollReadingAnchor
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.scroll.encodeScrollReadingAnchor

internal fun UserReadingData.copyWithUpdatedBookReadingProgress(
    chapterId: Identifier.Chapter,
    progress: Float,
    totalChapterCount: Int
): UserReadingData {
    val updated = copyWithUpdatedChapterReadingProgress(chapterId, progress)
    val readingProgress = if (totalChapterCount > 0) {
        (updated.maxChapterReadingProgressMap.values.sum() / totalChapterCount)
            .coerceIn(0f, 1f)
    } else {
        updated.readingProgress
    }
    return updated.copy(readingProgress = readingProgress)
}

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
    private val bookRepository: BookRepository,
    private val userDataRepository: UserDataRepository,
    val contentComponentRepository: ContentComponentRepository,
    private val linovelibBookmarkRepository: LinovelibBookmarkRepository,
    private val linovelibSyncRepository: LinovelibSyncRepository,
    linovelibChapterCommentRepository: LinovelibChapterCommentRepository,
    private val webBookDataSourceProvider: WebBookDataSourceProvider,
    @param:ApplicationContext private val applicationContext: Context
) : ViewModel() {
    val settingState = SettingState(userDataRepository, viewModelScope)
    private val _uiState = MutableReaderScreenUiState()
    val uiState: ReaderScreenUiState = _uiState
    private val readingBookListUserData =
        userDataRepository.userData(UserDataPath.ReadingBooks)
    private val coroutineScope = CoroutineScope(Dispatchers.IO)
    private var volumeCollectJob: Job? = null
    private var currentChapterContentJob: Job? = null
    private var prevChapterContentJob: Job? = null
    private var nextChapterContentJob: Job? = null
    private var prevRequestId: Identifier.Chapter? = null
    private var nextRequestId: Identifier.Chapter? = null
    private var chapterEntryJob: Job? = null
    private var bookmarkJob: Job? = null
    private var visitId = 0L
    private var scrollAnchor: ScrollReadingAnchor? = null
    private val scrollAnchors = mutableMapOf<Identifier.Chapter, ScrollReadingAnchor>()
    val imageHeader: Map<String, String>
        get() = webBookDataSourceProvider.value.imageHeader

    private val chapterCommentsController = ChapterCommentsController(
        coroutineScope = viewModelScope,
        dataSource = linovelibChapterCommentRepository,
        nowMillis = SystemClock::elapsedRealtime,
        onStateChanged = { _uiState.chapterCommentsUiState = it }
    )
    private var reportedProgressChapter: Identifier.Chapter? = null
    private var lastQueuedProgress: ReadingPosition? = null
    private val readingDataMutex = Mutex()
    private val progressUpdates = Channel<ReadingPosition>(Channel.UNLIMITED)

    init {
        coroutineScope.launch {
            for (position in progressUpdates) {
                try {
                    saveReadingProgress(position)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("ReaderViewModel", "Failed to save reading progress for ${position.chapterId}", error)
                }
            }
        }
    }

    override fun onCleared() {
        flushReadingProgress()
        progressUpdates.close()
    }

    private suspend fun addToReadingBook(bookId: Identifier.Book) {
        readingBookListUserData.update {
            val newList = it.toMutableList()
            if (it.contains(bookId))
                newList.remove(bookId)
            newList.add(bookId)
            return@update newList
        }
    }

    fun changeBookId(bookId: Identifier.Book) {
        if (uiState.bookId == bookId) return
        flushReadingProgress()
        currentChapterContentJob?.cancel()
        chapterEntryJob?.cancel()
        cancelAdjacentRequests()
        reportedProgressChapter = null
        scrollAnchors.clear()
        scrollAnchor = null
        Snapshot.withMutableSnapshot {
            _uiState.bookId = bookId
            _uiState.chapterId = null
            _uiState.bookVolumes = null
            _uiState.userReadingData = null
            _uiState.readingProgress = null
            _uiState.entryReady = false
            _uiState.restoreAnchor = null
            _uiState.currentChapterContent = null
            _uiState.preChapterContent = null
            _uiState.nextChapterContent = null
        }
        val isLinovelib = bookId.namespace == LinovelibConstants.SOURCE_ID.sourceNamespace
        chapterCommentsController.dismiss()
        bookmarkJob?.cancel()
        _uiState.isLinovelibSource = isLinovelib
        _uiState.bookmarkUiState = ReaderBookmarkUiState(isAvailable = isLinovelib)
        if (isLinovelib) {
            bookmarkJob = viewModelScope.launch {
                linovelibBookmarkRepository.getBookmarkFlow(bookId.id).flowOn(Dispatchers.IO).collect { bookmark ->
                    _uiState.bookmarkUiState = ReaderBookmarkUiState(
                        isAvailable = true,
                        chapterId = bookmark?.chapterId.orEmpty(),
                        chapterTitle = bookmark?.chapterTitle.orEmpty(),
                        syncState = bookmark?.syncState.orEmpty()
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            addToReadingBook(bookId)
            statsRepository.updateReadingStatistics(
                ReadingStatsUpdate(bookId = bookId, readEventDelta = 1)
            )
        }
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) { bookRepository.getUserReadingData(bookId) }
            if (uiState.bookId != bookId) return@launch
            Snapshot.withMutableSnapshot {
                if (_uiState.userReadingData == null) _uiState.userReadingData = data
            }
        }
        volumeCollectJob?.cancel()
        volumeCollectJob = viewModelScope.launch {
            bookRepository.getBookVolumesFlow(bookId)
                .flowOn(Dispatchers.IO)
                .collect {
                    _uiState.bookVolumes = it
                    uiState.currentChapterContent?.get()?.let(::updateAdjacentChapters)
                    flushReadingProgress()
                }
        }
    }

    private fun Flow<Result<ChapterContent, WebRequestError>>.mapToContentUiState() =
        flow<Result<ChapterContentUiState, WebRequestError>> {
            var previous: ChapterContentUiState? = null
            this@mapToContentUiState.collect { result ->
                emit(result.map { chapter ->
                    prepareScrollChapter(chapter, previous, contentComponentRepository::getContentDataListFromJson)
                        .also { previous = it }
                })
            }
        }.catch { error ->
            Log.e("ReaderViewModel", "Failed to prepare chapter content", error)
            emit(Err(WebRequestError("Chapter content failed", error.message.orEmpty(), error)))
        }

    private fun UserReadingData.savedProgress(chapterId: Identifier.Chapter?): Float =
        currentChapterReadingProgressMap[chapterId]?.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f

    fun openChapter(chapterId: Identifier.Chapter, restoreProgress: Boolean) =
        changeChapter(chapterId, if (restoreProgress) null else 0f)

    fun changeChapter(chapterId: Identifier.Chapter) = changeChapter(chapterId, null)

    private fun changeChapter(chapterId: Identifier.Chapter, progress: Float?) {
        val bookId = uiState.bookId ?: return
        if (chapterId == uiState.chapterId) return
        flushReadingProgress()
        reportedProgressChapter = null
        scrollAnchor = null
        val visit = ++visitId
        chapterEntryJob?.cancel()
        val loaded = listOfNotNull(
            uiState.preChapterContent,
            uiState.currentChapterContent,
            uiState.nextChapterContent,
        ).associateBy { it.get()?.id }
        val promoted = loaded[chapterId]
        currentChapterContentJob?.cancel()
        cancelAdjacentRequests()
        Snapshot.withMutableSnapshot {
            _uiState.chapterId = chapterId
            _uiState.chapterVisitId = visit
            _uiState.entryReady = progress != null
            _uiState.restoreAnchor = null
            _uiState.readingProgress = progress
            _uiState.currentChapterContent = promoted
            _uiState.preChapterContent = null
            _uiState.nextChapterContent = null
            promoted?.get()?.let { updateAdjacentChapters(it, loaded) }
        }
        if (progress == null) {
            // 只接收本次访问的存档；快速切章时旧请求不能覆盖新位置。
            chapterEntryJob = viewModelScope.launch {
                val data = uiState.userReadingData ?: withContext(Dispatchers.IO) {
                    bookRepository.getUserReadingData(bookId)
                }
                val anchor = scrollAnchors[chapterId] ?: withContext(Dispatchers.IO) {
                    decodeScrollReadingAnchor(
                        userDataRepository.userData(UserDataPath.Reader.ScrollRestoreAnchor.chapter(bookId, chapterId)).get()
                    )
                }
                if (visit != visitId || uiState.bookId != bookId) return@launch
                Snapshot.withMutableSnapshot {
                    _uiState.userReadingData = data
                    _uiState.readingProgress = data.savedProgress(chapterId)
                    _uiState.restoreAnchor = anchor
                    _uiState.entryReady = true
                }
            }
        }
        if (promoted == null) loadCurrentChapter(bookId, chapterId, visit)
    }

    fun retryChapter(chapterId: Identifier.Chapter, visit: Long) {
        val bookId = uiState.bookId ?: return
        if (chapterId != uiState.chapterId || visit != visitId ||
            uiState.currentChapterContent?.getError() == null
        ) return
        // 只重试正文请求，保留本次进入章节时的恢复方式和阅读位置。
        currentChapterContentJob?.cancel()
        _uiState.currentChapterContent = null
        loadCurrentChapter(bookId, chapterId, visit)
    }

    private fun loadCurrentChapter(bookId: Identifier.Book, chapterId: Identifier.Chapter, visit: Long) {
        currentChapterContentJob = viewModelScope.launch {
            bookRepository.getChapterContentFlow(chapterId, bookId, WebDataSourcePriority.High)
                .mapToContentUiState()
                .flowOn(Dispatchers.IO)
                .collect { result ->
                    if (visit != visitId || uiState.bookId != bookId || uiState.chapterId != chapterId) return@collect
                    Snapshot.withMutableSnapshot {
                        _uiState.currentChapterContent = result
                        result.onOk { updateAdjacentChapters(it) }
                    }
                }
        }
    }

    private fun cancelAdjacentRequests() {
        prevChapterContentJob?.cancel()
        nextChapterContentJob?.cancel()
        prevRequestId = null
        nextRequestId = null
    }

    private fun updateAdjacentChapters(
        chapter: ChapterContentUiState,
        loaded: Map<Identifier.Chapter?, Result<ChapterContentUiState, WebRequestError>> = emptyMap(),
    ) {
        val bookId = uiState.bookId ?: return
        val volumes = uiState.bookVolumes?.get()
        val previous = chapter.previousId(volumes)
        val next = chapter.nextId(volumes)
        if (previous != prevRequestId) {
            prevChapterContentJob?.cancel()
            prevRequestId = previous
            _uiState.preChapterContent = loaded[previous]?.takeIf { previous != null }
            prevChapterContentJob = if (_uiState.preChapterContent == null && previous != null) {
                loadAdjacent(bookId, previous) { _uiState.preChapterContent = it }
            } else null
        }
        if (next != nextRequestId) {
            nextChapterContentJob?.cancel()
            nextRequestId = next
            _uiState.nextChapterContent = loaded[next]?.takeIf { next != null }
            nextChapterContentJob = if (_uiState.nextChapterContent == null && next != null) {
                loadAdjacent(bookId, next) { _uiState.nextChapterContent = it }
            } else null
        }
    }

    private fun loadAdjacent(
        bookId: Identifier.Book,
        chapterId: Identifier.Chapter,
        onLoaded: (Result<ChapterContentUiState, WebRequestError>) -> Unit,
    ) = viewModelScope.launch {
        bookRepository.getChapterContentFlow(chapterId, bookId, WebDataSourcePriority.Low)
            .mapToContentUiState()
            .flowOn(Dispatchers.IO)
            .collect(onLoaded)
    }

    fun updateReadingProgress(
        chapterId: Identifier.Chapter,
        visit: Long,
        progress: Float,
        settled: Boolean,
        anchor: ScrollReadingAnchor? = null,
    ) {
        if (chapterId != uiState.chapterId || visit != visitId || !uiState.entryReady || !progress.isFinite()) return
        scrollAnchor = anchor
        if (anchor != null) scrollAnchors[chapterId] = anchor
        reportedProgressChapter = chapterId
        _uiState.readingProgress = progress.coerceIn(0f, 1f)
        if (settled) flushReadingProgress()
    }

    fun flushReadingProgress() {
        val bookId = uiState.bookId ?: return
        val chapter = uiState.currentChapterContent?.get() ?: return
        val progress = uiState.readingProgress ?: return
        if (reportedProgressChapter != chapter.id) return
        val totalChapters = uiState.bookVolumes?.get()?.allChapters?.size ?: 0
        val position = ReadingPosition(bookId, chapter.id, chapter.title, progress, totalChapters, scrollAnchor)
        if (position == lastQueuedProgress) return
        lastQueuedProgress = position
        _uiState.userReadingData = uiState.userReadingData
            ?.copyWithUpdatedChapterReadingProgress(chapter.id, progress)
        progressUpdates.trySend(position)
    }

    private suspend fun saveReadingProgress(position: ReadingPosition) {
        val total = position.totalChapters
        val currentTime = LocalDateTime.now()
        var finished = false
        readingDataMutex.withLock {
            position.anchor?.let { anchor ->
                userDataRepository.userData(UserDataPath.Reader.ScrollRestoreAnchor.chapter(position.bookId, position.chapterId))
                    .set(encodeScrollReadingAnchor(anchor))
            }
            bookRepository.updateUserReadingData(position.bookId) { data ->
                val updated = data.copyWithUpdatedBookReadingProgress(position.chapterId, position.progress, total)
                val progress = updated.readingProgress
                finished = data.readingProgress < 1f && progress >= 1f
                updated.copy(
                    lastReadTime = currentTime,
                    lastReadChapterId = position.chapterId,
                    lastReadChapterTitle = position.title,
                    readingProgress = progress,
                )
            }
        }
        if (finished) statsRepository.markBookFinished(position.bookId)
    }

    private data class ReadingPosition(
        val bookId: Identifier.Book,
        val chapterId: Identifier.Chapter,
        val title: String,
        val progress: Float,
        val totalChapters: Int,
        val anchor: ScrollReadingAnchor? = null,
    )

    fun updateTotalReadingTime(bookId: Identifier.Book, totalReadingTime: Int) {
        coroutineScope.launch {
            readingDataMutex.withLock {
                bookRepository.updateUserReadingData(bookId) {
                    it.copy(
                        lastReadTime = LocalDateTime.now(),
                        totalReadTime = it.totalReadTime + totalReadingTime
                    )
                }
            }
        }
    }

    fun accumulateReadingTime(bookId: Identifier.Book, seconds: Int) {
        coroutineScope.launch {
            statsRepository.accumulateBookReadTime(bookId, seconds)
        }
    }

    fun openChapterComments(context: ChapterEndContext) {
        if (!_uiState.isLinovelibSource || context.bookId != uiState.bookId?.id) return
        chapterCommentsController.open(context)
    }

    fun dismissChapterComments() {
        chapterCommentsController.dismiss()
    }

    fun selectChapterCommentTab(tab: ChapterCommentTab) {
        chapterCommentsController.selectTab(tab)
    }

    fun loadNextChapterComments() {
        chapterCommentsController.loadNextPage()
    }

    fun retryChapterComments(tab: ChapterCommentTab) {
        when (tab) {
            ChapterCommentTab.Hot -> chapterCommentsController.retryHot()
            ChapterCommentTab.All -> chapterCommentsController.retryAll()
        }
    }

    fun bookmarkCurrentChapter(): Boolean {
        val bookId = uiState.bookId
        if (!_uiState.bookmarkUiState.isAvailable || bookId == null) {
            showBookmarkToast(success = false, message = applicationContext.getString(R.string.bookmark_source_unavailable))
            return false
        }
        val chapter = _uiState.currentChapterContent?.get()
        if (chapter == null) {
            showBookmarkToast(success = false, message = applicationContext.getString(R.string.bookmark_chapter_unavailable))
            return false
        }
        val currentBookId = bookId.id
        val localChapterId = chapter.id.id.substringBefore('_')
        val targetWebChapterId = currentLinovelibWebChapterId().ifBlank { chapter.id.id }
        flushReadingProgress()
        showToast(applicationContext.getString(R.string.bookmark_adding))
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                withTimeout(8.seconds) {
                    linovelibSyncRepository.syncBookmarkToRemote(
                        bookId = currentBookId,
                        chapterPageId = targetWebChapterId
                    )
                }
            }.getOrElse { throwable ->
                if (throwable is TimeoutCancellationException) {
                    showToast(applicationContext.getString(R.string.bookmark_timeout))
                    return@launch
                }
                if (throwable is CancellationException) throw throwable
                Log.w("ReaderViewModel", "Linovelib bookmark sync failed", throwable)
                LinovelibRemoteBookmarkResult(
                    success = false,
                    message = throwable.linovelibUserMessage(applicationContext.resources).orEmpty()
                )
            }
            if (result.success) {
                linovelibBookmarkRepository.upsertRemoteBookmark(
                    bookId = currentBookId,
                    chapterId = localChapterId,
                    chapterTitle = chapter.title,
                    resolved = true
                )

            }
            showBookmarkToast(result.success, result.message)
        }
        return true
    }

    private fun showBookmarkToast(success: Boolean, message: String = "") {
        val toastMessage = if (success) {
            applicationContext.getString(R.string.bookmark_success)
        } else if (message.isBlank()) {
            applicationContext.getString(R.string.bookmark_failed)
        } else {
            applicationContext.getString(R.string.bookmark_failed_detail, message)
        }
        showToast(toastMessage)
    }

    private fun showToast(message: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun currentLinovelibWebChapterId(): String {
        val chapter = uiState.currentChapterContent?.get() ?: return ""
        return chapter.sourceContent.targetLinovelibChapterPageId(
            fallbackChapterId = chapter.id.id,
            readingProgress = uiState.readingProgress ?: 0f,
        )
    }

    fun prevChapter() {
        uiState.currentChapterContent?.get()?.previousId(uiState.bookVolumes?.get())
            ?.let { changeChapter(it, 1f) }
    }

    fun nextChapter() {
        uiState.currentChapterContent?.get()?.nextId(uiState.bookVolumes?.get())
            ?.let { changeChapter(it, 0f) }
    }
}
