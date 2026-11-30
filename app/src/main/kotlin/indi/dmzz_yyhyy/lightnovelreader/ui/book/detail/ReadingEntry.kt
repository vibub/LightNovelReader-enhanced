package indi.dmzz_yyhyy.lightnovelreader.ui.book.detail

import io.nightfish.lightnovelreader.api.identifier.Identifier
internal data class ReadingEntry(
    val chapterId: Identifier.Chapter,
    val restoreProgress: Boolean
)

internal fun hasReadingRecord(lastReadChapterId: Identifier.Chapter?): Boolean =
    lastReadChapterId != null

internal fun resolveReadingEntry(
    lastReadChapterId: Identifier.Chapter?,
    firstChapterId: Identifier.Chapter?
): ReadingEntry? {
    lastReadChapterId
        ?.let { return ReadingEntry(it, restoreProgress = true) }

    return firstChapterId
        ?.let { ReadingEntry(it, restoreProgress = false) }
}
