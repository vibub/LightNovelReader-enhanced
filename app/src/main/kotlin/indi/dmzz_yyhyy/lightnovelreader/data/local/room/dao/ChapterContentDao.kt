package indi.dmzz_yyhyy.lightnovelreader.data.local.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import kotlinx.coroutines.flow.Flow
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.AMBIGUOUS_CACHE_BOOK_PATTERN
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.ChapterContentEntity
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.identifier.Identifier
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.unscopedCacheBook

@Dao
interface ChapterContentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun update(chapterContent: ChapterContentEntity)

    suspend fun update(chapterContent: ChapterContent) =
        update(unscopedCacheBook(chapterContent.id.namespace), chapterContent)

    suspend fun update(bookId: Identifier.Book, chapterContent: ChapterContent) {
        update(ChapterContentEntity(chapterContent.id, chapterContent.title, chapterContent.content,
            chapterContent.prevChapter, chapterContent.nextChapter, bookId))
    }

    @Query("select * from chapter_content where id = :id and book_id = :bookId")
    suspend fun get(bookId: Identifier.Book, id: Identifier.Chapter): ChapterContentEntity?

    @Query("select * from chapter_content where id = :id and book_id not glob '$AMBIGUOUS_CACHE_BOOK_PATTERN' order by book_id limit 1")
    suspend fun get(id: Identifier.Chapter): ChapterContentEntity?

    @Transaction
    suspend fun getScoped(bookId: Identifier.Book, id: Identifier.Chapter): ChapterContentEntity? =
        get(bookId, id) ?: get(unscopedCacheBook(id.namespace), id)

    @Query("select id from chapter_content where id = :id and book_id = :bookId")
    suspend fun getId(bookId: Identifier.Book, id: Identifier.Chapter): Identifier.Chapter?

    @Query("select id from chapter_content where id = :id and book_id not glob '$AMBIGUOUS_CACHE_BOOK_PATTERN' limit 1")
    suspend fun getId(id: Identifier.Chapter): Identifier.Chapter?

    @Query("select id from chapter_content where book_id = :bookId")
    suspend fun getIds(bookId: Identifier.Book): List<Identifier.Chapter>

    @Query("select id from chapter_content where book_id = :bookId")
    fun getIdsFlow(bookId: Identifier.Book): Flow<List<Identifier.Chapter>>

    @Query("delete from chapter_content where book_id = :bookId and id = :id")
    suspend fun delete(bookId: Identifier.Book, id: Identifier.Chapter)

    @Query("delete from chapter_content where book_id = :bookId and id in (:ids)")
    suspend fun deleteByIds(bookId: Identifier.Book, ids: List<Identifier.Chapter>)

    @Query("delete from chapter_content where book_id in (:bookIds)")
    suspend fun deleteByBookIds(bookIds: List<Identifier.Book>)

    /** 在同一事务认领没有书本归属的旧缓存，避免同一份正文被多个书本采用。 */
    @Transaction
    suspend fun migrateLegacyCachedChapterIds(bookId: Identifier.Book, chapterIds: List<Identifier.Chapter>): List<Identifier.Chapter> {
        val unscoped = unscopedCacheBook(bookId.namespace)
        return chapterIds.distinct().filter { id ->
            val old = get(unscoped, id) ?: return@filter false
            val adopted = get(bookId, id) == null
            if (adopted) update(old.copy(bookId = bookId))
            delete(unscoped, id)
            adopted
        }
    }

    @Query("delete from chapter_content WHERE id GLOB 'chapter:' || :namespace || ':*'")
    suspend fun clear(namespace: String)

    @Query("delete from chapter_content where id in (:ids)")
    suspend fun deleteByIds(ids: List<Identifier.Chapter>)

    @Update
    suspend fun updateEntities(vararg entities: ChapterContentEntity)

    @Query("select * from chapter_content WHERE id GLOB 'chapter:' || :namespace || ':*'")
    suspend fun getAllEntities(namespace: String): List<ChapterContentEntity>
}
