package indi.dmzz_yyhyy.lightnovelreader.ui.bookmanager

import com.github.michaelbull.result.Result
import indi.dmzz_yyhyy.lightnovelreader.data.storage.BookStorageUsage
import indi.dmzz_yyhyy.lightnovelreader.data.storage.LocalBookClearTarget
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.flow.Flow
import java.time.LocalDateTime

data class LocalBookItem(
    val id: Identifier.Book,
    val bookInformationFlow: Flow<Result<BookInformation, WebRequestError>>,
    val size: Long,
    val chapterCount: Int,
    val volumeCount: Int,
    val lastReadTime: LocalDateTime? = null,
    val bookInformationBytes: Long = 0L,
    val volumeBytes: Long = 0L,
    val chapterInformationBytes: Long = 0L,
    val chapterContentBytes: Long = 0L,
    val offlineContentBytes: Long = 0L,
    val readingRecordBytes: Long = 0L
) {
    val hasChapterContent: Boolean
        get() = chapterContentBytes + offlineContentBytes > 0L

    fun bytesOf(target: LocalBookClearTarget): Long = when (target) {
        LocalBookClearTarget.VolumeAndChapterIndex -> volumeBytes + chapterInformationBytes
        LocalBookClearTarget.ChapterContent -> chapterContentBytes + offlineContentBytes
        LocalBookClearTarget.ReadingRecord -> readingRecordBytes
    }
}

internal fun BookStorageUsage.toLocalBookItem(
    bookInformationFlow: Flow<Result<BookInformation, WebRequestError>>,
    chapterCount: Int,
    volumeCount: Int,
    readingRecordBytes: Long,
    lastReadTime: LocalDateTime? = null
) = LocalBookItem(
    id = bookId,
    bookInformationFlow = bookInformationFlow,
    size = totalBytes + readingRecordBytes,
    chapterCount = chapterCount,
    volumeCount = volumeCount,
    lastReadTime = lastReadTime,
    bookInformationBytes = bookInformationBytes,
    volumeBytes = volumeBytes,
    chapterInformationBytes = chapterInformationBytes,
    chapterContentBytes = chapterContentBytes,
    offlineContentBytes = offlineContentBytes,
    readingRecordBytes = readingRecordBytes
)
