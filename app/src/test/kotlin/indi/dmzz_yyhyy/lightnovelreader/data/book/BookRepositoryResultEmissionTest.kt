package indi.dmzz_yyhyy.lightnovelreader.data.book

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadState
import indi.dmzz_yyhyy.lightnovelreader.data.download.ChapterDownloadStatus
import io.nightfish.lightnovelreader.api.book.BookVolumes
import io.nightfish.lightnovelreader.api.book.ChapterContent
import io.nightfish.lightnovelreader.api.book.ChapterInformation
import io.nightfish.lightnovelreader.api.book.Volume
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BookRepositoryResultEmissionTest {
    @Test
    fun remoteErrorDoesNotReplaceUsableLocalValue() {
        assertFalse(shouldEmitRemoteResult<String, String>(true, Err("network")))
    }

    @Test
    fun remoteErrorIsEmittedWithoutUsableLocalValue() {
        assertTrue(shouldEmitRemoteResult<String, String>(false, Err("network")))
    }

    @Test
    fun remoteSuccessReplacesUsableLocalValue() {
        assertTrue(shouldEmitRemoteResult(true, Ok("fresh")))
    }

    @Test
    fun chapterWithoutLocalCacheAlwaysRequestsRemote() {
        assertTrue(
            shouldRequestRemoteChapter(
                hasUsableLocal = false,
                wasRecentlyFetched = true
            )
        )
    }

    @Test
    fun staleLocalChapterRequestsRemoteRefresh() {
        assertTrue(
            shouldRequestRemoteChapter(
                hasUsableLocal = true,
                wasRecentlyFetched = false
            )
        )
    }

    @Test
    fun recentlyFetchedLocalChapterSkipsDuplicateRemoteRequest() {
        assertFalse(
            shouldRequestRemoteChapter(
                hasUsableLocal = true,
                wasRecentlyFetched = true
            )
        )
    }

    @Test
    fun retryKeepsOnlyIncompleteChaptersForSelectedDownload() {
        val states = mapOf(
            "completed" to ChapterDownloadState(ChapterDownloadStatus.COMPLETED),
            "partial" to ChapterDownloadState(ChapterDownloadStatus.PARTIAL),
            "failed" to ChapterDownloadState(ChapterDownloadStatus.FAILED),
            "queued" to ChapterDownloadState(ChapterDownloadStatus.QUEUED)
        )

        assertEquals(
            listOf("partial", "failed"),
            retryChapterIds(
                chapterIds = listOf("completed", "partial", "failed", "queued", "missing", "missing"),
                states = states,
                queueAll = false
            )
        )
    }

    @Test
    fun retryQueuesUntrackedChaptersForFullBookDownload() {
        val states = mapOf(
            "completed" to ChapterDownloadState(ChapterDownloadStatus.COMPLETED),
            "queued" to ChapterDownloadState(ChapterDownloadStatus.QUEUED)
        )

        assertEquals(
            listOf("queued", "missing"),
            retryChapterIds(
                chapterIds = listOf("completed", "queued", "missing"),
                states = states,
                queueAll = true
            )
        )
    }

    @Test
    fun bookshelfKeepsLocalPlaceholderWhenRemoteFails() = runBlocking {
        val results = preserveLocalFallback(
            local = "同步书名",
            remote = flowOf(Err("network"))
        ).toList()

        assertEquals(listOf(Ok("同步书名")), results)
    }

    @Test
    fun bookshelfReplacesLocalPlaceholderWhenRemoteSucceeds() = runBlocking {
        val results = preserveLocalFallback(
            local = "同步书名",
            remote = flowOf(Ok("完整详情"))
        ).toList()

        assertEquals(listOf(Ok("同步书名"), Ok("完整详情")), results)
    }

    @Test
    fun bookshelfEmitsRemoteErrorWithoutLocalFallback() = runBlocking {
        val results = preserveLocalFallback<String, String>(
            local = null,
            remote = flowOf(Err("network"))
        ).toList()

        assertEquals(listOf(Err("network")), results)
    }

    @Test
    fun titleOnlyBookInformationIsPlaceholder() {
        assertFalse(
            isUsableBookInformationData(
                id = "2890",
                title = "义妹生活",
                hasCover = false,
                subtitle = "",
                author = "",
                description = "",
                hasTags = false,
                publishingHouse = "",
                wordCount = 0,
                lastUpdated = LocalDateTime.MIN,
                isComplete = false
            )
        )
    }

    @Test
    fun parsedBookInformationIsUsable() {
        assertTrue(
            isUsableBookInformationData(
                id = "2890",
                title = "义妹生活",
                hasCover = false,
                subtitle = "",
                author = "三河ごーすと",
                description = "",
                hasTags = false,
                publishingHouse = "",
                wordCount = 0,
                lastUpdated = LocalDateTime.MIN,
                isComplete = false
            )
        )
    }

    @Test
    fun emptyVolumesAreNotUsable() {
        assertFalse(isUsableBookVolumes(BookVolumes(Identifier.Book("test", "2890"), emptyList())))
    }

    @Test
    fun volumesWithChapterAreUsable() {
        assertTrue(
            isUsableBookVolumes(
                BookVolumes(
                    bookId = Identifier.Book("test", "2890"),
                    volumes = listOf(
                        Volume(
                            volumeId = Identifier.Volume("test", "2890_0"),
                            volumeTitle = "第一卷",
                            chapters = listOf(ChapterInformation(Identifier.Chapter("test", "142735"), "插图"))
                        )
                    )
                )
            )
        )
    }

    @Test
    fun chapterWithoutComponentsIsNotUsable() {
        assertFalse(
            isUsableChapterContent(
                ChapterContent(
                    id = Identifier.Chapter("test", "142735"),
                    title = "插图",
                    content = buildJsonObject { putJsonArray("components") {} },
                    prevChapter = null,
                    nextChapter = Identifier.Chapter("test", "142736")
                )
            )
        )
    }

    @Test
    fun legacyLinovelibWarningIsNotUsableAsCachedChapterContent() {
        val cached = ChapterContent(
            id = Identifier.Chapter("test", "142735"),
            title = "正文",
            content = buildJsonObject {
                putJsonArray("components") { addJsonObject {} }
                put("linovelibParserWarning", "旧版解析失败提示")
            },
            prevChapter = null,
            nextChapter = null
        )
        assertFalse(isUsableChapterContent(cached))
    }

    @Test
    fun chapterWithComponentIsUsable() {
        assertTrue(
            isUsableChapterContent(
                ChapterContent(
                    id = Identifier.Chapter("test", "142735"),
                    title = "插图",
                    content = buildJsonObject {
                        putJsonArray("components") {
                            addJsonObject { }
                        }
                    },
                    prevChapter = null,
                    nextChapter = Identifier.Chapter("test", "142736")
                )
            )
        )
    }
}
