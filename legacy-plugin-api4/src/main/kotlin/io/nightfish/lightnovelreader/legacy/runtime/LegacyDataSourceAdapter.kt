package io.nightfish.lightnovelreader.legacy.runtime

import com.github.michaelbull.result.fold
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.api.web.WebDataSource
import io.nightfish.lightnovelreader.api.web.explore.ExplorePageProvider
import io.nightfish.lightnovelreader.api.web.search.SearchResult
import io.nightfish.lightnovelreader.legacy.contract.*
import kotlinx.coroutines.flow.map

/** 将旧 API 4 数据源投影为新旧类加载器间的纯数据契约。 */
fun adaptLegacyDataSource(source: WebBookDataSource): LegacyDataSource {
    val sourceId = source.id
    val metadata = source.javaClass.getAnnotation(WebDataSource::class.java)
    val explorePages = (source.explorePageProvider as? ExplorePageProvider.DefaultExplorePageProvider)
        ?.let { provider ->
            provider.explorePageIdList.mapNotNull { pageId ->
                val page = provider.exploreTapPageDataSourceMap[pageId] ?: return@mapNotNull null
                LegacyExplorePage(pageId, page.title) {
                    page.getRowsFlow().map { rows ->
                        rows.map { row ->
                            LegacyExploreRow(row.title, row.bookList.map { book ->
                                LegacyExploreBook(book.id, book.title, book.author, book.coverUri.toString())
                            })
                        }
                    }
                }
            }
        }.orEmpty()

    return LegacyDataSource(
        namespace = sourceId.namespace,
        id = sourceId.id,
        name = metadata?.name.orEmpty(),
        provider = metadata?.provider.orEmpty(),
        permits = source.permits,
        imageHeaders = source.imageHeader.toMap(),
        offline = source.isOffLineFlow,
        checkOffline = source::isOffLine,
        onLoad = source::onLoad,
        explorePages = explorePages,
        search = { type, keyword ->
            val searchType = source.searchProvider.searchTypes.firstOrNull { it.type == type }
            if (searchType == null) {
                kotlinx.coroutines.flow.flowOf(LegacySearchEvent(LegacySearchEvent.Kind.ERROR, message = "Unknown search type: $type"))
            } else {
                source.searchProvider.search(searchType, keyword).map { event ->
                    when (event) {
                        is SearchResult.SingleBook -> LegacySearchEvent(LegacySearchEvent.Kind.SINGLE_BOOK, bookId = event.bookId)
                        is SearchResult.MultipleBook -> LegacySearchEvent(LegacySearchEvent.Kind.MULTIPLE_BOOK, bookId = event.bookId)
                        is SearchResult.Error -> LegacySearchEvent(LegacySearchEvent.Kind.ERROR, message = event.error.message.orEmpty())
                        is SearchResult.End -> LegacySearchEvent(LegacySearchEvent.Kind.END)
                        is SearchResult.Empty -> LegacySearchEvent(LegacySearchEvent.Kind.EMPTY)
                    }
                }
            }
        },
        suggestions = source.searchProvider::getSearchSuggestions,
        bookInformation = { id ->
            source.getBookInformation(id).fold(
                success = { info ->
                    LegacyResult(value = LegacyBookInformation(
                        info.id, info.title, info.subtitle, info.coverUri.toString(), info.author,
                        info.description, info.tags.toList(), info.publishingHouse,
                        LegacyWordCount(info.wordCount.count, info.wordCount.unit), info.lastUpdated.toString(), info.isComplete
                    ))
                },
                failure = { error -> LegacyResult(error = LegacyRequestError(error.title, error.message, error.throwable?.message)) }
            )
        },
        bookVolumes = { id ->
            source.getBookVolumes(id).fold(
                success = { volumes -> LegacyResult(value = LegacyBookVolumes(
                    volumes.bookId,
                    volumes.volumes.map { volume -> LegacyVolume(volume.volumeId, volume.volumeTitle,
                        volume.chapters.map { LegacyChapterInformation(it.id, it.title) }) }
                )) },
                failure = { error -> LegacyResult(error = LegacyRequestError(error.title, error.message, error.throwable?.message)) }
            )
        },
        chapterContent = { chapterId, bookId ->
            source.getChapterContent(chapterId, bookId).fold(
                success = { content -> LegacyResult(value = LegacyChapterContent(
                    content.id, content.title, content.content.toString(), content.prevChapter, content.nextChapter
                )) },
                failure = { error -> LegacyResult(error = LegacyRequestError(error.title, error.message, error.throwable?.message)) }
            )
        }
    )
}
