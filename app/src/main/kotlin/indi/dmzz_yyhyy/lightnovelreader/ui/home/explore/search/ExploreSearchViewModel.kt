package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.map
import dagger.hilt.android.lifecycle.HiltViewModel
import indi.dmzz_yyhyy.lightnovelreader.data.bookshelf.BookshelfRepository
import indi.dmzz_yyhyy.lightnovelreader.data.explore.ExploreRepository
import indi.dmzz_yyhyy.lightnovelreader.data.text.TextProcessingRepository
import indi.dmzz_yyhyy.lightnovelreader.data.userdata.UserDataRepository
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.search.LinovelibSearchProvider
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.search.LinovelibWebSearchRequest
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.search.toBookPage
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.BookPager
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.userdata.update
import io.nightfish.lightnovelreader.api.web.BookPageResult
import io.nightfish.lightnovelreader.api.web.OptionValues
import io.nightfish.lightnovelreader.api.web.explore.filter.FilterValues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val SUBMITTED_KEYWORD = "submittedKeyword"

@HiltViewModel
class ExploreSearchViewModel @Inject constructor(
    exploreRepository: ExploreRepository,
    bookshelfRepository: BookshelfRepository,
    private val textProcessingRepository: TextProcessingRepository,
    userDataRepository: UserDataRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val provider = exploreRepository.searchProvider
    private val webProvider = provider as? LinovelibSearchProvider
    private val historyData = userDataRepository.userData(UserDataPath.Search.History)
    private val pager = BookPager<Request>(viewModelScope) { request, cursor ->
        if (webProvider != null) awaitWebPage(request.keyword, cursor)
        else provider.loadPage(request.keyword, request.settings, request.filters, cursor)
    }
    private var pendingWebPage by mutableStateOf<PendingWebPage?>(null)
    private var nextWebRequestId = 0L
    internal val webSearchRequest get() = pendingWebPage?.request
    internal val usesLinovelibWebSearch get() = webProvider != null
    private var suggestionsJob: Job? = null
    internal val pageState = pager.state
    internal val settingDefinitions = provider.settings
    internal val filterDefinitions = provider.filters
    internal var settings by mutableStateOf(OptionValues.Empty)
        private set
    internal var filters by mutableStateOf(FilterValues())
        private set
    // 不从进程重建状态自动重放 Linovelib 网页搜索。
    internal var submittedKeyword by mutableStateOf(
        if (webProvider == null) savedStateHandle.get<String>(SUBMITTED_KEYWORD) else null
    )
        private set
    internal var searchUiState by mutableStateOf(ExploreSearchUiState())
        private set
    internal var bookshelfIds by mutableStateOf(emptySet<Identifier.Book>())
        private set

    init {
        pager.setLocalFilters(filterDefinitions.map { it.predicate(filters.local) })
        reload()
        viewModelScope.launch {
            historyData.getFlow().collect { values ->
                searchUiState = searchUiState.copy(history = values.orEmpty().asReversed().distinct())
            }
        }
        viewModelScope.launch {
            bookshelfRepository.getAllBookshelfBookIdsFlow().collect { bookshelfIds = it.toSet() }
        }
    }

    @Composable
    internal fun getSearchTip(): String = provider.getSearchTip(settings)

    internal fun updateSuggestions(value: String) {
        suggestionsJob?.cancel()
        searchUiState = searchUiState.copy(suggestions = emptyList())
        if (value.isBlank()) return
        val recent = searchUiState.history
        suggestionsJob = viewModelScope.launch {
            val values = withContext(Dispatchers.IO) {
                provider.getSearchSuggestions(recent, value)
            }.distinct()
            searchUiState = searchUiState.copy(suggestions = values)
        }
    }

    internal fun search(input: String) {
        val query = input.trim()
        if (query.isEmpty()) return
        submittedKeyword = query
        if (webProvider == null) savedStateHandle[SUBMITTED_KEYWORD] = query
        reload()
        viewModelScope.launch {
            historyData.update { it.filterNot { entry -> entry == query } + query }
        }
    }

    internal fun returnToSearch() {
        submittedKeyword = null
        savedStateHandle.remove<String>(SUBMITTED_KEYWORD)
        pager.clear()
    }

    internal fun changeSettings(values: OptionValues) {
        if (settings == values) return
        settings = values
        reload()
    }

    internal fun updateFilters(values: FilterValues) {
        val previous = filters
        filters = values
        pager.setLocalFilters(filterDefinitions.map { it.predicate(values.local) })
        if (values.dataSource != previous.dataSource) reload()
    }

    internal fun append() = pager.append()
    internal fun retry() = pager.retry()
    internal fun processBook(book: BookInformation) = textProcessingRepository.processBookInformation { book }

    internal fun deleteHistory(entry: String) {
        viewModelScope.launch { historyData.update { it - entry } }
    }

    internal fun clearHistory() {
        viewModelScope.launch { historyData.update { emptyList() } }
    }

    private fun reload() {
        val query = submittedKeyword ?: return
        pager.start(Request(query, settings, filters.dataSource))
    }

    private suspend fun awaitWebPage(keyword: String, cursor: String?): Result<BookPageResult, WebRequestError> =
        withContext(Dispatchers.Main.immediate) {
            val page = cursor?.toIntOrNull() ?: 1
            val pending = PendingWebPage(LinovelibWebSearchRequest(++nextWebRequestId, keyword, page))
            val existingIds = pageState.value.allBookIds.toHashSet()
            pendingWebPage = pending
            try {
                pending.result.await().map { result ->
                    // 重复末页不再提供下一页，且不覆盖已有书目。
                    if (result is BookPageResult.Page && cursor != null && result.books.none { it.id !in existingIds }) {
                        result.copy(nextCursor = null)
                    } else result
                }
            } finally {
                pending.result.cancel()
                if (pendingWebPage === pending) pendingWebPage = null
            }
        }

    internal suspend fun acceptWebPage(requestId: Long, url: String, html: String): Boolean {
        val pending = pendingWebPage?.takeIf { it.request.id == requestId && it.result.isActive } ?: return false
        val provider = webProvider ?: return false
        val result = try {
            val page = withContext(Dispatchers.Default) { provider.parseWebSearchPage(pending.request, url, html) }
                ?: return false
            Ok(page.toBookPage())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Err(provider.webSearchError(error))
        }
        return pendingWebPage === pending && pending.result.complete(result)
    }

    internal fun acceptWebBook(requestId: Long, book: Identifier.Book) {
        pendingWebPage?.takeIf { it.request.id == requestId && it.request.page == 1 }
            ?.result?.complete(Ok(BookPageResult.OpenBook(book)))
    }

    internal fun failWebPage(requestId: Long, error: WebRequestError) {
        pendingWebPage?.takeIf { it.request.id == requestId }?.result?.complete(Err(error))
    }

    private data class PendingWebPage(
        val request: LinovelibWebSearchRequest,
        val result: CompletableDeferred<Result<BookPageResult, WebRequestError>> = CompletableDeferred()
    )

    private data class Request(
        val keyword: String,
        val settings: OptionValues,
        val filters: OptionValues
    )
}
