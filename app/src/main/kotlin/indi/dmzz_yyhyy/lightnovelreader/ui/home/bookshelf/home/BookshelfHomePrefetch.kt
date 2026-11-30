package indi.dmzz_yyhyy.lightnovelreader.ui.home.bookshelf.home

import io.nightfish.lightnovelreader.api.identifier.Identifier
import androidx.compose.runtime.Immutable

internal enum class BookshelfBookSection {
    Updated,
    Pinned,
    All,
}

internal data class BookshelfBookListItem(
    val section: BookshelfBookSection,
    val id: Identifier.Book,
)

@Immutable
data class BookshelfVisibleWindow(
    val detailBookIds: Set<Identifier.Book> = emptySet(),
    val updatedBookIds: Set<Identifier.Book> = emptySet(),
)

internal fun parseBookshelfBookListItemKey(key: Any?): BookshelfBookListItem? {
    val value = key as? String ?: return null
    val id = value.substringAfter('_', "").let {
        runCatching { Identifier.parseAs<Identifier.Book>(it) }.getOrNull()
    } ?: return null
    return when {
        value.startsWith("updated_") -> BookshelfBookListItem(
            section = BookshelfBookSection.Updated,
            id = id
        )
        value.startsWith("pinned_") -> BookshelfBookListItem(
            section = BookshelfBookSection.Pinned,
            id = id
        )
        value.startsWith("book_") -> BookshelfBookListItem(
            section = BookshelfBookSection.All,
            id = id
        )
        else -> null
    }
}

private fun parseBookId(value: String): Identifier.Book? =
    runCatching { Identifier.parseAs<Identifier.Book>(value) }.getOrNull()

internal fun createBookshelfVisibleWindow(
    visibleItemKeys: List<Any?>,
    updatedBookIds: List<Identifier.Book>,
    updatedExpanded: Boolean,
    pinnedBookIds: List<Identifier.Book>,
    pinnedExpanded: Boolean,
    allBookIds: List<Identifier.Book>,
    allExpanded: Boolean,
    prefetchDistance: Int = 4,
    initialWindowSize: Int = 8,
): BookshelfVisibleWindow {
    require(prefetchDistance >= 0)
    require(initialWindowSize >= 0)

    val sections = listOf(
        BookshelfVisibleSection(
            section = BookshelfBookSection.Updated,
            bookIds = updatedBookIds,
            expanded = updatedExpanded,
        ),
        BookshelfVisibleSection(
            section = BookshelfBookSection.Pinned,
            bookIds = pinnedBookIds,
            expanded = pinnedExpanded,
        ),
        BookshelfVisibleSection(
            section = BookshelfBookSection.All,
            bookIds = allBookIds,
            expanded = allExpanded,
        ),
    )

    val detailIds = linkedSetOf<Identifier.Book>()
    val updatedIds = linkedSetOf<Identifier.Book>()
    val visibleItems = visibleItemKeys.mapNotNull(::parseBookshelfBookListItemKey)
        .filter { item ->
            sections.firstOrNull { it.section == item.section }
                ?.let { it.expanded && item.id in it.bookIds } == true
        }

    if (visibleItems.isEmpty()) {
        sections.firstOrNull { it.expanded && it.bookIds.isNotEmpty() }
            ?.bookIds
            ?.take(initialWindowSize)
            ?.forEach { id ->
                detailIds += id
                if (sections.first { it.expanded && it.bookIds.contains(id) }.section == BookshelfBookSection.Updated) {
                    updatedIds += id
                }
            }
        return BookshelfVisibleWindow(detailIds, updatedIds)
    }

    visibleItems.forEach { item ->
        val section = sections.first { it.section == item.section }
        val index = section.bookIds.indexOf(item.id)
        if (index < 0) return@forEach
        val start = (index - prefetchDistance).coerceAtLeast(0)
        val end = (index + prefetchDistance).coerceAtMost(section.bookIds.lastIndex)
        section.bookIds.subList(start, end + 1).forEach { id ->
            detailIds += id
            if (section.section == BookshelfBookSection.Updated) {
                updatedIds += id
            }
        }
    }

    return BookshelfVisibleWindow(detailIds, updatedIds)
}

internal fun shouldKeepExistingBookInformation(
    hasExisting: Boolean,
    remoteSucceeded: Boolean,
): Boolean = hasExisting || remoteSucceeded

internal fun mergeLatestChapterTitle(
    previousTitle: String?,
    requestedTitle: String?,
    requestSucceeded: Boolean,
): String? = if (requestSucceeded) requestedTitle else previousTitle

private data class BookshelfVisibleSection(
    val section: BookshelfBookSection,
    val bookIds: List<Identifier.Book>,
    val expanded: Boolean,
)
