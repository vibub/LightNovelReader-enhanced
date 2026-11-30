package indi.dmzz_yyhyy.lightnovelreader.data.book

import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.get
import indi.dmzz_yyhyy.lightnovelreader.data.web.EmptyWebDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.web.proxy.ProxyCachedWebBookDataSource
import indi.dmzz_yyhyy.lightnovelreader.data.web.proxy.ProxyWebBookDataSource
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.book.BookVolumes
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.ChapterInformation
import io.nightfish.lightnovelreader.api.book.Volume
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.util.Cache
import io.nightfish.lightnovelreader.api.web.WebBookDataSource
import io.nightfish.lightnovelreader.api.web.WebDataSourcePriority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ProxyCachedWebBookDataSourceTest {
    @Test
    fun repeatedRequestUsesRequestKeyCache() = runBlocking {
        val source = FakeCachingSource()
        val proxy = ProxyCachedWebBookDataSource(DirectProxy(source))

        val bookId = source.bookId("2890")
        val first = proxy.getBookVolumes(bookId).get()!!
        val second = proxy.getBookVolumes(bookId).get()!!

        assertEquals(1, source.volumeRequestCount)
        assertEquals(first, second)
    }

    @Test
    fun differentRequestKeysDoNotShareCachedValue() = runBlocking {
        val source = FakeCachingSource()
        val proxy = ProxyCachedWebBookDataSource(DirectProxy(source))

        val firstBookId = source.bookId("2890")
        val secondBookId = source.bookId("4800")
        val first = proxy.getBookVolumes(firstBookId).get()!!
        val second = proxy.getBookVolumes(secondBookId).get()!!

        assertEquals(2, source.volumeRequestCount)
        assertEquals(firstBookId, first.bookId)
        assertEquals(secondBookId, second.bookId)
    }

    @Test
    fun chapterRequestKeyKeepsChapterAndBookIdsDistinct() = runBlocking {
        val source = FakeCachingSource()
        val proxy = ProxyCachedWebBookDataSource(DirectProxy(source))

        val firstChapterId = source.chapterId("ab")
        val secondChapterId = source.chapterId("a")
        val firstBookId = source.bookId("c")
        val secondBookId = source.bookId("bc")
        val first = proxy.getChapterContent(firstChapterId, firstBookId).get()!!
        val second = proxy.getChapterContent(secondChapterId, secondBookId).get()!!

        assertEquals(firstChapterId, first.id)
        assertEquals(secondChapterId, second.id)
        assertEquals(2, source.chapterRequestCount)
    }

    private class FakeCachingSource : WebBookDataSource by EmptyWebDataSource {
        override val id = Identifier.DataSource("test", "cached-source")
        override val cache = Cache(timeout = 60_000)
        var volumeRequestCount = 0
        var chapterRequestCount = 0

        fun bookId(id: String) = this.id.child(Identifier::Book, id)
        fun chapterId(id: String) = this.id.child(Identifier::Chapter, id)

        override suspend fun getBookVolumes(id: Identifier.Book): Result<BookVolumes, WebRequestError> {
            volumeRequestCount++
            return Ok(
                BookVolumes(
                    bookId = id,
                    volumes = listOf(
                        Volume(
                            volumeId = this.id.child(Identifier::Volume, "${id.id}_0"),
                            volumeTitle = "正文",
                            chapters = listOf(
                                ChapterInformation(this.id.child(Identifier::Chapter, "${id.id}_chapter"), "章节")
                            )
                        )
                    )
                )
            )
        }

        override suspend fun getChapterContent(
            chapterId: Identifier.Chapter,
            bookId: Identifier.Book
        ): Result<ChapterContent, WebRequestError> {
            chapterRequestCount++
            return Ok(
                ChapterContent(
                    id = chapterId,
                    title = bookId.id,
                    content = kotlinx.serialization.json.JsonObject(emptyMap())
                )
            )
        }
    }

    private class DirectProxy(
        override val origin: WebBookDataSource
    ) : ProxyWebBookDataSource {
        override val proxiedWebBookDataSource: ProxyWebBookDataSource
            get() = this

        override suspend fun getBookInformation(
            id: Identifier.Book,
            priority: WebDataSourcePriority
        ): Result<BookInformation, WebRequestError> = origin.getBookInformation(id)

        override suspend fun getBookVolumes(
            id: Identifier.Book,
            priority: WebDataSourcePriority
        ): Result<BookVolumes, WebRequestError> = origin.getBookVolumes(id)

        override suspend fun getChapterContent(
            chapterId: Identifier.Chapter,
            bookId: Identifier.Book,
            priority: WebDataSourcePriority
        ): Result<ChapterContent, WebRequestError> = origin.getChapterContent(chapterId, bookId)
    }
}
