package indi.dmzz_yyhyy.lightnovelreader.ui.home.bookshelf

import androidx.compose.runtime.Stable
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.bookshelf.Bookshelf
import io.nightfish.lightnovelreader.api.bookshelf.BookshelfSortType

@Stable
data class BookshelfUiState(
    val id: Identifier.Bookshelf,
    val name: String,
    val sortType: BookshelfSortType,
    val sortReversed: Boolean,
    val autoCache: Boolean,
    val systemUpdateReminder: Boolean,
    val allBookIds: List<Identifier.Book>,
    val pinnedBookIds: List<Identifier.Book>,
    val updatedBookIds: List<Identifier.Book>
)

fun Bookshelf.toBookshelfUiState() = BookshelfUiState(
    id = id,
    name = name,
    sortType = sortType,
    sortReversed = sortReversed,
    autoCache = autoCache,
    systemUpdateReminder = systemUpdateReminder,
    allBookIds = allBookIds,
    pinnedBookIds = pinnedBookIds,
    updatedBookIds = updatedBookIds
)
