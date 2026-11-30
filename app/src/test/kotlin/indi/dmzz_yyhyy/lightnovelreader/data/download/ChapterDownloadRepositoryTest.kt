package indi.dmzz_yyhyy.lightnovelreader.data.download

import indi.dmzz_yyhyy.lightnovelreader.data.local.room.dao.ChapterContentDao
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.dao.ChapterDownloadDao
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.ChapterContentEntity
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.ChapterDownloadEntity
import indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity.unscopedCacheBook
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterDownloadRepositoryTest {
    @Test
    fun queueDeduplicatesIdsAndSkipsCompletedCachedChapter() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(setOf("cached"))
        statusDao.upsert(
            ChapterDownloadEntity(
                sourceId = 1,
                bookId = "book",
                chapterId = "cached",
                status = ChapterDownloadStatus.COMPLETED.name
            )
        )
        val repository = ChapterDownloadRepository(statusDao, contentDao)

        val queuedChapterIds = repository.queue(
            sourceId = 1,
            bookId = book("book"),
            chapterIds = chapters("cached", "queued", "queued")
        )

        assertEquals(listOf("queued"), queuedChapterIds)
        assertEquals(listOf("queued"), statusDao.getQueuedChapterIds(1, "book"))
    }

    @Test
    fun forceRefreshQueuesCompletedCachedChapter() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(setOf("cached"))
        statusDao.upsert(
            ChapterDownloadEntity(
                sourceId = 1,
                bookId = "book",
                chapterId = "cached",
                status = ChapterDownloadStatus.COMPLETED.name
            )
        )
        val repository = ChapterDownloadRepository(statusDao, contentDao)

        repository.queue(1, book("book"), chapters("cached"), forceRefresh = true)

        assertEquals(listOf("cached"), statusDao.getQueuedChapterIds(1, "book"))
    }

    @Test
    fun legacyContentIsMigratedWithoutCreatingDownloadStatus() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(emptySet(), legacyIds = setOf("chapter"))
        val repository = ChapterDownloadRepository(statusDao, contentDao)
        val book = book("book")
        val chapter = chapters("chapter").single()

        repository.migrateLegacyCachedChapters(book, listOf(chapter, chapter))

        assertEquals(chapter, contentDao.getId(book, chapter))
        assertEquals(null, contentDao.getId(unscopedCacheBook(book.namespace), chapter))
        assertEquals(null, statusDao.getStatus(3, "book", "chapter"))
    }

    @Test
    fun existingScopedContentIsNotMarkedAsDownloaded() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(setOf("chapter"))
        val repository = ChapterDownloadRepository(statusDao, contentDao)
        val book = book("book")

        repository.migrateLegacyCachedChapters(book, chapters("chapter"))

        assertEquals(null, statusDao.getStatus(3, "book", "chapter"))
        assertTrue(repository.getStates(3, book).isEmpty())
    }

    @Test
    fun partialContentIsAvailableOfflineButNotFullyDownloaded() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(setOf("chapter"))
        statusDao.upsert(
            ChapterDownloadEntity(
                sourceId = 1,
                bookId = "book",
                chapterId = "chapter",
                status = ChapterDownloadStatus.PARTIAL.name
            )
        )
        val repository = ChapterDownloadRepository(statusDao, contentDao)

        val chapterIds = chapters("chapter")
        assertTrue(repository.isOfflineReady(1, book("book"), chapterIds.single()))
        assertFalse(repository.isBookFullyDownloaded(1, book("book"), chapterIds))
    }

    @Test
    fun statusesAreIsolatedBySourceAndBook() = runBlocking {
        val statusDao = InMemoryChapterDownloadDao()
        val contentDao = FakeChapterContentDao(setOf("chapter"), scopedBookId = "book-a")
        statusDao.upsert(
            ChapterDownloadEntity(
                sourceId = 1,
                bookId = "book-a",
                chapterId = "chapter",
                status = ChapterDownloadStatus.COMPLETED.name
            )
        )
        val repository = ChapterDownloadRepository(statusDao, contentDao)

        assertEquals(ChapterDownloadStatus.COMPLETED, repository.getStates(1, book("book-a"))["chapter"]!!.status)
        assertTrue(repository.getStates(2, Identifier.Book("other", "book-a")).isEmpty())
        assertTrue(repository.getStates(1, book("book-b")).isEmpty())
    }

    private fun book(id: String) = Identifier.Book("test", id)

    private fun chapters(vararg ids: String) = ids.map { Identifier.Chapter("test", it) }

    private class InMemoryChapterDownloadDao : ChapterDownloadDao {
        private val entities = mutableMapOf<Triple<Int, String, String>, ChapterDownloadEntity>()

        override suspend fun upsert(entity: ChapterDownloadEntity) {
            entities[Triple(entity.sourceId, entity.bookId, entity.chapterId)] = entity
        }

        override suspend fun upsertAll(entities: List<ChapterDownloadEntity>) {
            for (entity in entities) upsert(entity)
        }

        override suspend fun getByBook(sourceId: Int, bookId: String): List<ChapterDownloadEntity> =
            entities.values.filter { it.sourceId == sourceId && it.bookId == bookId }

        override fun getByBookFlow(sourceId: Int, bookId: String): Flow<List<ChapterDownloadEntity>> =
            flowOf(entities.values.filter { it.sourceId == sourceId && it.bookId == bookId })

        override suspend fun getAll(): List<ChapterDownloadEntity> = entities.values.toList()

        override suspend fun getStatus(sourceId: Int, bookId: String, chapterId: String): String? =
            entities[Triple(sourceId, bookId, chapterId)]?.status

        override suspend fun delete(sourceId: Int, bookId: String, chapterId: String) {
            entities.remove(Triple(sourceId, bookId, chapterId))
        }

        override suspend fun getQueuedChapterIds(sourceId: Int, bookId: String): List<String> =
            getByBook(sourceId, bookId)
                .filter { it.status == ChapterDownloadStatus.QUEUED.name }
                .sortedWith(compareBy({ it.updatedAt }, { it.chapterId }))
                .map { it.chapterId }

        override suspend fun resetDownloading(sourceId: Int, bookId: String, updatedAt: Long) {
            getByBook(sourceId, bookId)
                .filter { it.status == ChapterDownloadStatus.DOWNLOADING.name }
                .forEach {
                    upsert(it.copy(status = ChapterDownloadStatus.QUEUED.name, updatedAt = updatedAt))
                }
        }

        override suspend fun deletePending(sourceId: Int, bookId: String) {
            getByBook(sourceId, bookId)
                .filter {
                    it.status == ChapterDownloadStatus.QUEUED.name ||
                        it.status == ChapterDownloadStatus.DOWNLOADING.name
                }
                .forEach { delete(sourceId, bookId, it.chapterId) }
        }

        override suspend fun deleteByChapterIds(sourceId: Int, bookId: String, chapterIds: List<String>) {
            chapterIds.forEach { delete(sourceId, bookId, it) }
        }

        override suspend fun deleteByBook(sourceId: Int, bookId: String) {
            getByBook(sourceId, bookId).forEach { delete(sourceId, bookId, it.chapterId) }
        }

        override suspend fun clear() = entities.clear()
    }

    private class FakeChapterContentDao(
        scopedIds: Set<String>,
        legacyIds: Set<String> = emptySet(),
        scopedBookId: String = "book"
    ) : ChapterContentDao {
        private val rows = mutableMapOf<Pair<Identifier.Book, Identifier.Chapter>, ChapterContentEntity>()

        init {
            fun seed(bookId: Identifier.Book, ids: Set<String>) {
                ids.forEach { raw ->
                    val id = Identifier.Chapter(bookId.namespace, raw)
                    rows[bookId to id] = ChapterContentEntity(
                        id, raw, JsonObject(emptyMap()), null, null, bookId
                    )
                }
            }
            seed(Identifier.Book("test", scopedBookId), scopedIds)
            seed(unscopedCacheBook("test"), legacyIds)
        }

        override suspend fun update(chapterContent: ChapterContentEntity) {
            rows[chapterContent.bookId to chapterContent.id] = chapterContent
        }

        override suspend fun get(bookId: Identifier.Book, id: Identifier.Chapter) = rows[bookId to id]
        override suspend fun get(id: Identifier.Chapter) = rows.values.firstOrNull { it.id == id }
        override suspend fun getId(bookId: Identifier.Book, id: Identifier.Chapter) = get(bookId, id)?.id
        override suspend fun getId(id: Identifier.Chapter) = get(id)?.id
        private fun idsFor(bookId: Identifier.Book) = rows.keys.filter { it.first == bookId }.map { it.second }
        override suspend fun getIds(bookId: Identifier.Book) = idsFor(bookId)
        override fun getIdsFlow(bookId: Identifier.Book) = flowOf(idsFor(bookId))
        override suspend fun delete(bookId: Identifier.Book, id: Identifier.Chapter) { rows.remove(bookId to id) }
        override suspend fun deleteByIds(bookId: Identifier.Book, ids: List<Identifier.Chapter>) {
            rows.keys.removeAll { (owner, chapter) -> owner == bookId && chapter in ids }
        }
        override suspend fun deleteByBookIds(bookIds: List<Identifier.Book>) {
            rows.keys.removeAll { it.first in bookIds }
        }
        override suspend fun clear(namespace: String) { rows.keys.removeAll { it.second.namespace == namespace } }
        override suspend fun deleteByIds(ids: List<Identifier.Chapter>) { rows.keys.removeAll { it.second in ids } }
        override suspend fun updateEntities(vararg entities: ChapterContentEntity) = entities.forEach { update(it) }
        override suspend fun getAllEntities(namespace: String) = rows.values.filter { it.id.namespace == namespace }
    }
}
