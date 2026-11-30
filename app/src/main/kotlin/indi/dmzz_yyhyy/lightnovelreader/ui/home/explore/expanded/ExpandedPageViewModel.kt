package indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.expanded

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.mapError
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.bookshelf.BookshelfRepository
import indi.dmzz_yyhyy.lightnovelreader.data.explore.ExploreRepository
import indi.dmzz_yyhyy.lightnovelreader.data.explore.ManagedExploreExpandedPageDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.text.TextProcessingRepository
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.explore.LinovelibFilterBrowserDataSource
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.explore.LinovelibFilterDocumentLoader
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.linovelibUserMessage
import indi.dmzz_yyhyy.lightnovelreader.ui.home.explore.BookPager
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.web.OptionValues
import io.nightfish.lightnovelreader.api.web.explore.ExploreExpandedPageDataSource
import io.nightfish.lightnovelreader.api.web.explore.ExplorePageProvider
import io.nightfish.lightnovelreader.api.web.explore.filter.FilterValues
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ExpandedPageViewModel @Inject constructor(
    exploreRepository: ExploreRepository,
    bookshelfRepository: BookshelfRepository,
    private val textProcessingRepository: TextProcessingRepository,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    private val provider =
        exploreRepository.explorePageProvider as? ExplorePageProvider.DefaultExplorePageProvider
    private var dataSource: ExploreExpandedPageDataSource? = null
    private var filtersJob: Job? = null
    private var webRequestJob: Job? = null
    private var filterDocumentLoader: LinovelibFilterDocumentLoader? = null
    private val pager = BookPager<Request>(viewModelScope) { request, cursor ->
        request.dataSource.loadPage(cursor, request.filters).mapError { error ->
            if (request.dataSource !is LinovelibFilterBrowserDataSource) error
            else error.copy(
                title = "",
                message = error.throwable?.linovelibUserMessage(context.resources)
                    ?: context.getString(R.string.load_failed)
            )
        }
    }
    internal val pageState = pager.state
    internal var uiState by mutableStateOf(ExpandedPageUiState())
        private set

    init {
        viewModelScope.launch {
            bookshelfRepository.getAllBookshelfBookIdsFlow().collect {
                uiState = uiState.copy(bookshelfIds = it.toSet())
            }
        }
    }

    internal fun open(id: String) {
        val page = provider?.exploreExpandedPages?.get(id)
        if (page === uiState.page) return
        clearPage()
        val source = page as? ExploreExpandedPageDataSource
        dataSource = source
        uiState = uiState.copy(page = page, filterDefinitions = source?.filters.orEmpty())
        applyLocalFilters()
        if (source is ManagedExploreExpandedPageDataSource) {
            filtersJob = viewModelScope.launch {
                source.filtersFlow.collect { definitions ->
                    uiState = uiState.copy(filterDefinitions = definitions)
                    applyLocalFilters()
                }
            }
        }
        filterDocumentLoader = (source as? LinovelibFilterBrowserDataSource)?.filterDocumentLoader
        webRequestJob = filterDocumentLoader?.let { loader ->
            viewModelScope.launch {
                loader.requests.collect { uiState = uiState.copy(webRequest = it) }
            }
        }
        startPage()
    }

    internal fun updateFilters(values: FilterValues) {
        val previous = uiState.filters
        if (previous == values) return
        uiState = uiState.copy(filters = values)
        applyLocalFilters()
        if (values.dataSource != previous.dataSource) startPage()
    }

    internal fun refresh() {
        (dataSource as? ManagedExploreExpandedPageDataSource)
            ?.invalidateResultCache(uiState.filters.dataSource)
        startPage()
    }

    internal suspend fun acceptLinovelibFilterPage(requestId: Long, url: String, html: String): Boolean =
        filterDocumentLoader?.acceptPage(requestId, url, html) == true

    internal fun failLinovelibFilterRequest(requestId: Long, message: String) {
        filterDocumentLoader?.fail(requestId, message)
    }

    internal fun clearPage() {
        pager.clear()
        filtersJob?.cancel()
        webRequestJob?.cancel()
        filterDocumentLoader?.resetSession()
        filterDocumentLoader = null
        dataSource = null
        uiState = ExpandedPageUiState(bookshelfIds = uiState.bookshelfIds)
    }

    override fun onCleared() = clearPage()

    private fun applyLocalFilters() = pager.setLocalFilters(
        uiState.filterDefinitions.map { it.predicate(uiState.filters.local) }
    )

    private fun startPage() {
        val source = dataSource ?: return
        pager.start(Request(source, uiState.filters.dataSource))
    }

    internal fun append() = pager.append()
    internal fun retry() = pager.retry()
    internal fun processBook(book: BookInformation) = textProcessingRepository.processBookInformation { book }
    internal fun processTitle(title: String) = textProcessingRepository.processText { title }

    private data class Request(val dataSource: ExploreExpandedPageDataSource, val filters: OptionValues)
}
