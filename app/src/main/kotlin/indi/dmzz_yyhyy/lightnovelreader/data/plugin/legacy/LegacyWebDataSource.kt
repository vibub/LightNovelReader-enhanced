package indi.dmzz_yyhyy.lightnovelreader.data.plugin.legacy

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import indi.dmzz_yyhyy.lightnovelreader.R
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.book.BookVolumes
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.ChapterInformation
import io.nightfish.lightnovelreader.api.book.Volume
import io.nightfish.lightnovelreader.api.book.WordCount
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.explore.ExploreBooksRow
import io.nightfish.lightnovelreader.api.explore.ExploreDisplayBook
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.web.BookPageResult
import io.nightfish.lightnovelreader.api.web.OptionValues
import io.nightfish.lightnovelreader.api.web.PageBook
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.api.web.WebDataSourceItem
import io.nightfish.lightnovelreader.api.web.explore.AbstractDefaultExplorePageProvider
import io.nightfish.lightnovelreader.api.web.explore.ExplorePageProvider
import io.nightfish.lightnovelreader.api.web.explore.ExploreTapPageDataSource
import io.nightfish.lightnovelreader.api.web.search.SearchOption
import io.nightfish.lightnovelreader.api.web.search.SearchProvider
import io.nightfish.lightnovelreader.api.web.search.SearchSetting
import io.nightfish.lightnovelreader.legacy.contract.LegacyDataSource
import io.nightfish.lightnovelreader.legacy.contract.LegacyResult
import io.nightfish.lightnovelreader.legacy.contract.LegacySearchEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.LocalDateTime

/** 宿主侧包装器；仅接收跨加载器契约，所有 api 类型均在宿主内转换。 */
internal class LegacyWebDataSource(private val source: LegacyDataSource) : WebBookDataSource {
    override val id = Identifier.DataSource(source.namespace, source.id)
    val item = WebDataSourceItem(id, source.name, source.provider)
    override val permits: Int get() = source.permits.coerceAtLeast(1)
    override val imageHeader: Map<String, String> get() = source.imageHeaders
    override val isOffLineFlow = source.offline
    override val offLine: Boolean get() = isOffLineFlow.value
    override suspend fun isOffLine() = source.checkOffline()
    override fun onLoad() = source.onLoad()

    override val searchProvider: SearchProvider = object : SearchProvider {
        private val scope = SearchSetting.SingleChoice(
            id = "scope",
            title = { stringResource(R.string.explore_search_scope) },
            options = listOf(
                SearchOption("title") { stringResource(R.string.explore_search_by_title) },
                SearchOption("author") { stringResource(R.string.explore_search_by_author) },
            ),
            defaultId = "title",
        )
        override val settings = listOf(scope)

        @Composable
        override fun getSearchTip(settings: OptionValues) = stringResource(
            if (settings[scope.key] == "author") R.string.explore_search_author_hint
            else R.string.explore_search_title_hint,
        )

        override fun getSearchSuggestions(history: List<String>, keyword: String): List<String> =
            source.suggestions(history, keyword)

        override suspend fun loadPage(
            keyword: String,
            settings: OptionValues,
            filters: OptionValues,
            cursor: String?
        ): Result<BookPageResult, WebRequestError> {
            if (cursor != null) return Ok(BookPageResult.Page(emptyList(), null))
            val searchType = settings[scope.key]
            var terminal: LegacySearchEvent? = null
            val bookIds = linkedSetOf<String>()
            return try {
                source.search(searchType, keyword).takeWhile { event ->
                    when (event.kind) {
                        LegacySearchEvent.Kind.MULTIPLE_BOOK, LegacySearchEvent.Kind.EMPTY -> true
                        else -> {
                            terminal = event
                            false
                        }
                    }
                }.collect { it.bookId?.let(bookIds::add) }
                val result = terminal
                when (result?.kind) {
                    LegacySearchEvent.Kind.SINGLE_BOOK -> Ok(BookPageResult.OpenBook(bookIdentifier(requireNotNull(result.bookId))))
                    LegacySearchEvent.Kind.ERROR -> Err(WebRequestError("", "", IllegalStateException(result.message.orEmpty())))
                    else -> Ok(BookPageResult.Page(bookIds.map { pageBook(it) }, null))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Err(WebRequestError("", "", error))
            }
        }
    }

    override val explorePageProvider: ExplorePageProvider = object : AbstractDefaultExplorePageProvider() {
        init {
            source.explorePages.forEach { page ->
                registerTapPage(page.id, object : ExploreTapPageDataSource {
                    override val title: String = page.title
                    override fun getRowsFlow() = page.rows().map { rows ->
                        rows.map { row ->
                            // 旧展开页使用有状态的 loadMore 协议，这里只提供可点击书目的卡片行。
                            ExploreBooksRow(row.title, row.books.map { book ->
                                ExploreDisplayBook(bookIdentifier(book.id), book.title, book.author, Uri.parse(book.coverUri))
                            })
                        }
                    }
                })
            }
        }
    }

    override suspend fun getBookInformation(id: Identifier.Book) = source.bookInformation(id.id).toHostResult { info ->
        BookInformation(
            id = bookIdentifier(info.id), title = info.title, subtitle = info.subtitle,
            coverUri = Uri.parse(info.coverUri), author = info.author, description = info.description,
            tags = info.tags.filter(String::isNotBlank).map { this.id.child(Identifier::Tag, it) },
            publishingHouse = info.publishingHouse,
            wordCount = info.wordCount.unit?.let { WordCount(info.wordCount.count, it) } ?: WordCount(info.wordCount.count),
            lastUpdated = LocalDateTime.parse(info.lastUpdated), isComplete = info.isComplete
        )
    }

    override suspend fun getBookVolumes(id: Identifier.Book) = source.bookVolumes(id.id).toHostResult { data ->
        BookVolumes(bookIdentifier(data.bookId), data.volumes.map { volume ->
            Volume(this.id.child(Identifier::Volume, volume.id), volume.title,
                volume.chapters.map { ChapterInformation(chapterIdentifier(it.id), it.title) })
        })
    }

    override suspend fun getChapterContent(chapterId: Identifier.Chapter, bookId: Identifier.Book) =
        source.chapterContent(chapterId.id, bookId.id).toHostResult { data ->
            ChapterContent(
                id = chapterIdentifier(data.id), title = data.title,
                content = Json.parseToJsonElement(data.contentJson).jsonObject,
                prevChapter = data.previousChapterId?.let(::chapterIdentifier),
                nextChapter = data.nextChapterId?.let(::chapterIdentifier)
            )
        }

    private suspend fun pageBook(rawId: String): PageBook {
        val id = bookIdentifier(rawId)
        return PageBook(id, getBookInformation(id))
    }

    private fun bookIdentifier(rawId: String) = id.child(Identifier::Book, rawId)
    private fun chapterIdentifier(rawId: String) = id.child(Identifier::Chapter, rawId)
}

private fun <T, R> LegacyResult<T>.toHostResult(transform: (T) -> R): Result<R, WebRequestError> =
    value?.let { Ok(transform(it)) } ?: run {
        val failure = requireNotNull(error)
        Err(WebRequestError(failure.title, failure.message,
            failure.causeMessage?.let(::IllegalStateException)))
    }
