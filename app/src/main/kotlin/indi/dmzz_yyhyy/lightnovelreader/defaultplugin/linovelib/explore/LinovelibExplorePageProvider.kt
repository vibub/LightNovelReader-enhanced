package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.explore

import android.net.Uri
import androidx.core.net.toUri
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.data.explore.RefreshableExploreTapPageDataSource
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book.LinovelibWebsiteDataSource
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.LinovelibJsoup
import io.nightfish.lightnovelreader.api.explore.ExploreBooksRow
import io.nightfish.lightnovelreader.api.explore.ExploreDisplayBook
import io.nightfish.lightnovelreader.api.web.explore.AbstractDefaultExplorePageProvider
import io.nightfish.lightnovelreader.api.web.explore.ExploreExpandedPage
import io.nightfish.lightnovelreader.api.web.explore.ExploreTapPageDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.jsoup.nodes.Document

class LinovelibExplorePageProvider internal constructor(
    private val homepageLoader: LinovelibExploreHomepageLoader,
    loadFilterDocument: suspend (String) -> Document,
    private val filterDocumentLoader: LinovelibFilterDocumentLoader? = null,
    private val filterTitle: (() -> String)? = null
) : AbstractDefaultExplorePageProvider() {
    private val filterPageCache = LinovelibFilterPageCache(loadFilterDocument)
    constructor(jsoup: LinovelibJsoup, getString: (Int) -> String) : this(
        jsoup, LinovelibFilterDocumentLoader(jsoup, getString), getString
    )

    private constructor(
        jsoup: LinovelibJsoup,
        filterDocumentLoader: LinovelibFilterDocumentLoader,
        getString: (Int) -> String
    ) : this(
        homepageLoader = LinovelibExploreHomepageLoader(
            loadDesktopSnapshot = {
                LinovelibExploreHomepageParser.parse(
                    jsoup.getDocument(
                        url = LinovelibConstants.BASE_URL,
                        referer = LinovelibConstants.BASE_URL,
                        retryTime = 0,
                        userAgentMode = LinovelibJsoup.UserAgentMode.Desktop
                    )
                )
            }
        ),
        // 移动 HTTP 优先；仅真实验证文档转交同源移动 WebView，不补抓单本详情。
        loadFilterDocument = filterDocumentLoader::loadDocument,
        filterDocumentLoader = filterDocumentLoader,
        filterTitle = { getString(R.string.explore_filter_title) }
    )

    init {
        LinovelibExplorePage.entries.forEach { page ->
            registerTapPage(
                page.pageId,
                LinovelibExploreTapPage(
                    page = page,
                    homepageLoader = homepageLoader,
                    onPublishingHousesLoaded = ::registerPublishingHousePages
                )
            )
        }
    }

    @Volatile
    private var publishingHousePages: Map<String, ExploreExpandedPage> = emptyMap()

    override val exploreExpandedPages: Map<String, ExploreExpandedPage>
        get() = super.exploreExpandedPages + publishingHousePages

    internal fun registerPublishingHousePages(publishingHouses: List<LinovelibExplorePublishingHouse>) {
        publishingHousePages = publishingHouses.associate { publishingHouse ->
            publishingHouse.expandedPageDataSourceId to LinovelibFilterPageDataSource(
                initialPublishingHouse = publishingHouse.title,
                pageCache = filterPageCache,
                filterDocumentLoader = filterDocumentLoader,
                title = filterTitle?.invoke() ?: publishingHouse.title
            )
        }
    }
}

private class LinovelibExploreTapPage(
    private val page: LinovelibExplorePage,
    private val homepageLoader: LinovelibExploreHomepageLoader,
    private val onPublishingHousesLoaded: (List<LinovelibExplorePublishingHouse>) -> Unit
) : ExploreTapPageDataSource, RefreshableExploreTapPageDataSource {
    override val title: String = page.title

    override fun getRowsFlow(): Flow<List<ExploreBooksRow>> = flow {
        val snapshot = homepageLoader.getSnapshot()
        when (page) {
            LinovelibExplorePage.Home -> emit(snapshot.sections(page).toExploreRows())
            LinovelibExplorePage.Ranking -> {
                emit(
                    snapshot.sections(page).map { (section, books) ->
                        section to books.map { it.copy(author = "") }
                    }.toExploreRows()
                )
            }
            LinovelibExplorePage.PublishingHouse -> {
                onPublishingHousesLoaded(snapshot.publishingHouses)
                emit(
                    snapshot.publishingHouses.mapNotNull { publishingHouse ->
                        publishingHouse.books.toExploreDisplayBooks()
                            .takeIf(List<ExploreDisplayBook>::isNotEmpty)
                            ?.let { books ->
                                ExploreBooksRow(
                                    title = publishingHouse.title,
                                    bookList = books,
                                    expandable = true,
                                    expandedPageDataSourceId = publishingHouse.expandedPageDataSourceId
                                )
                            }
                    }
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun invalidateCache() {
        homepageLoader.invalidate()
    }
}

private fun List<Pair<LinovelibExploreSection, List<LinovelibWebsiteDataSource.LinovelibExploreBook>>>.toExploreRows(): List<ExploreBooksRow> =
    mapNotNull { (section, books) ->
        books.toExploreDisplayBooks()
            .takeIf(List<ExploreDisplayBook>::isNotEmpty)
            ?.let { ExploreBooksRow(section.title, it) }
    }

private fun List<LinovelibWebsiteDataSource.LinovelibExploreBook>.toExploreDisplayBooks(): List<ExploreDisplayBook> =
    map { book ->
        val coverUrl = book.coverUrl.ifBlank { inferLinovelibCoverUrl(book.id) }
        ExploreDisplayBook(
            id = LinovelibConstants.bookIdentifier(book.id),
            title = book.title,
            author = book.author,
            coverUri = LinovelibJsoup.normalizeCoverUrl(coverUrl)
                .takeIf(String::isNotBlank)
                ?.toUri()
                ?: Uri.EMPTY
        )
    }
