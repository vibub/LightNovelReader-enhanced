package indi.dmzz_yyhyy.lightnovelreader.data.storage

import androidx.room.withTransaction
import indi.dmzz_yyhyy.lightnovelreader.data.book.BookRepository
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.LightNovelReaderDatabase
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BookCacheRepository @Inject constructor(
    private val database: LightNovelReaderDatabase,
    private val bookRepository: BookRepository,
    private val storageUsageRepository: StorageUsageRepository
) {
    private val _clears = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val clears = _clears.asSharedFlow()

    internal data class Details(
        val usage: BookStorageUsage,
        val chapterCount: Int,
        val volumeCount: Int,
        val readingRecordBytes: Long
    )

    internal suspend fun getDetails(bookId: Identifier.Book): Details = withContext(Dispatchers.IO) {
        val volumes = database.bookVolumesDao().getVolumeEntitiesByBookId(bookId)
        Details(
            usage = storageUsageRepository.getBookUsage(bookId),
            chapterCount = volumes.sumOf { it.chapterIds.size },
            volumeCount = volumes.size,
            readingRecordBytes = database.storageStatsDao().getUserReadingBytes()
                .firstOrNull { it.id == bookId }?.bytes ?: 0L
        )
    }

    suspend fun clear(
        bookId: Identifier.Book,
        targets: List<LocalBookClearTarget>
    ): Int = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) return@withContext 0

        val volumeEntities = database.bookVolumesDao().getVolumeEntitiesByBookId(bookId)
        val chapterIds = volumeEntities
            .flatMap { it.chapterIds }
            .distinct()
        val targetSet = targets.toSet()
        val hasReadingRecord = database.userReadingDataDao().getEntity(bookId) != null
        val chapterContentCount = if (LocalBookClearTarget.ChapterContent in targetSet) {
            database.chapterContentDao().getIds(bookId).size
        } else {
            0
        }

        if (LocalBookClearTarget.ChapterContent in targetSet) {
            bookRepository.clearCachedChapters(bookId, chapterIds)
        }
        database.withTransaction {
            if (LocalBookClearTarget.VolumeAndChapterIndex in targetSet) {
                database.bookVolumesDao().deleteChapterInformation(bookId)
                database.bookVolumesDao().deleteByBookIds(listOf(bookId))
            }
            if (LocalBookClearTarget.ChapterContent in targetSet) {
                database.chapterContentDao().deleteByBookIds(listOf(bookId))
            }
            if (LocalBookClearTarget.ReadingRecord in targetSet && hasReadingRecord) {
                database.userReadingDataDao().deleteByIds(listOf(bookId))
            }
        }

        storageUsageRepository.invalidateSnapshot()
        _clears.emit(Unit)

        var clearedCount = 0
        if (LocalBookClearTarget.VolumeAndChapterIndex in targetSet) {
            clearedCount += volumeEntities.size + chapterIds.size
        }
        clearedCount += chapterContentCount
        if (LocalBookClearTarget.ReadingRecord in targetSet && hasReadingRecord) {
            clearedCount += 1
        }
        clearedCount
    }
}
