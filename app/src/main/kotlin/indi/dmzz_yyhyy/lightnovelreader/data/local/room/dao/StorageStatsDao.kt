package indi.dmzz_yyhyy.lightnovelreader.data.local.room.dao

import androidx.room.Dao
import androidx.room.Query
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.BookStorageRow
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.ChapterStorageRow
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.VolumeStorageRow
import io.nightfish.lightnovelreader.api.identifier.Identifier

@Dao
interface StorageStatsDao {
    @Query(
        """
        select
            id as id,
            (
                ifnull(length(cast(id as blob)), 0) +
                ifnull(length(cast(title as blob)), 0) +
                ifnull(length(cast(subtitle as blob)), 0) +
                ifnull(length(cast(cover_uri as blob)), 0) +
                ifnull(length(cast(author as blob)), 0) +
                ifnull(length(cast(description as blob)), 0) +
                ifnull(length(cast(tags as blob)), 0) +
                ifnull(length(cast(publishing_house as blob)), 0) +
                ifnull(length(cast(word_count as blob)), 0) +
                ifnull(length(cast(last_update as blob)), 0) +
                1
            ) as bytes
        from book_information
        """
    )
    suspend fun getBookInformationBytes(): List<BookStorageRow>

    @Query(
        """
        select
            book_id as bookId,
            chapter_id_list as chapterIdList,
            (
                ifnull(length(cast(book_id as blob)), 0) +
                ifnull(length(cast(volume_id as blob)), 0) +
                ifnull(length(cast(volume_title as blob)), 0) +
                ifnull(length(cast(chapter_id_list as blob)), 0) +
                4
            ) as bytes
        from volume
        """
    )
    suspend fun getVolumeStorageRows(): List<VolumeStorageRow>

    @Query(SELECT_CHAPTER_INFORMATION_BYTES)
    suspend fun getChapterInformationBytes(): List<ChapterStorageRow>

    @Query("$SELECT_CHAPTER_INFORMATION_BYTES where book_id in (:bookId, :legacyBookId)")
    suspend fun getChapterInformationBytes(
        bookId: Identifier.Book,
        legacyBookId: Identifier.Book
    ): List<ChapterStorageRow>

    @Query(SELECT_CHAPTER_CONTENT_BYTES)
    suspend fun getChapterContentBytes(): List<ChapterStorageRow>

    @Query("$SELECT_CHAPTER_CONTENT_BYTES where book_id in (:bookId, :legacyBookId)")
    suspend fun getChapterContentBytes(
        bookId: Identifier.Book,
        legacyBookId: Identifier.Book
    ): List<ChapterStorageRow>

    @Query(
        """
        select
            id as id,
            (
                ifnull(length(cast(id as blob)), 0) +
                ifnull(length(cast(last_read_time as blob)), 0) +
                ifnull(length(cast(total_read_time as blob)), 0) +
                ifnull(length(cast(reading_progress as blob)), 0) +
                ifnull(length(cast(last_read_chapter_id as blob)), 0) +
                ifnull(length(cast(last_read_chapter_title as blob)), 0) +
                ifnull(length(cast(current_chapter_reading_progress_map as blob)), 0) +
                ifnull(length(cast(max_chapter_reading_progress_map as blob)), 0)
            ) as bytes
        from user_reading_data
        """
    )
    suspend fun getUserReadingBytes(): List<BookStorageRow>

    @Query(
        """
        select ifnull(sum(
            ifnull(length(cast(id as blob)), 0) +
            ifnull(length(cast(title as blob)), 0) +
            ifnull(length(cast(subtitle as blob)), 0) +
            ifnull(length(cast(cover_uri as blob)), 0) +
            ifnull(length(cast(author as blob)), 0) +
            ifnull(length(cast(description as blob)), 0) +
            ifnull(length(cast(tags as blob)), 0) +
            ifnull(length(cast(publishing_house as blob)), 0) +
            ifnull(length(cast(word_count as blob)), 0) +
            ifnull(length(cast(last_update as blob)), 0) +
            1
        ), 0) as bytes
        from book_information
        """
    )
    suspend fun totalBookInformationBytes(): Long?

    @Query(
        """
        select ifnull(sum(
            ifnull(length(cast(book_id as blob)), 0) +
            ifnull(length(cast(volume_id as blob)), 0) +
            ifnull(length(cast(volume_title as blob)), 0) +
            ifnull(length(cast(chapter_id_list as blob)), 0) +
            4
        ), 0) as bytes
        from volume
        """
    )
    suspend fun totalVolumeBytes(): Long?

    @Query(
        """
        select ifnull(sum(
            ifnull(length(cast(id as blob)), 0) +
            ifnull(length(cast(title as blob)), 0)
        ), 0) as bytes
        from chapter_information
        """
    )
    suspend fun totalChapterInformationBytes(): Long?
}

private const val SELECT_CHAPTER_INFORMATION_BYTES = """
        select
            id as id,
            book_id as bookId,
            (
                ifnull(length(cast(id as blob)), 0) +
                ifnull(length(cast(book_id as blob)), 0) +
                ifnull(length(cast(title as blob)), 0)
            ) as bytes
        from chapter_information
"""

private const val SELECT_CHAPTER_CONTENT_BYTES = """
        select
            id as id,
            book_id as bookId,
            (
                ifnull(length(cast(id as blob)), 0) +
                ifnull(length(cast(book_id as blob)), 0) +
                ifnull(length(cast(title as blob)), 0) +
                ifnull(length(cast(content as blob)), 0) +
                ifnull(length(cast(lastChapter as blob)), 0) +
                ifnull(length(cast(nextChapter as blob)), 0)
            ) as bytes
        from chapter_content
"""
