package indi.dmzz_yyhyy.lightnovelreader.ui.book.detail

import io.nightfish.lightnovelreader.api.book.UserReadingData
import io.nightfish.lightnovelreader.api.identifier.Identifier
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailReadingActionsTest {
    private val book = Identifier.Book("test", "book")
    private val first = Identifier.Chapter("test", "chapter-1")
    private val second = Identifier.Chapter("test", "chapter-2")
    private val third = Identifier.Chapter("test", "chapter-3")

    private fun readingData(progress: Float) = UserReadingData(
        id = book,
        currentChapterReadingProgressMap = mapOf(first to progress),
        maxChapterReadingProgressMap = mapOf(first to progress)
    )

    @Test
    fun markSelectedChaptersAsReadUpdatesCurrentAndMaxProgress() {
        val updated = readingData(0.25f).copyWithMarkedChaptersAsRead(
            chapterIds = listOf(second),
            allChapterIds = listOf(first, second, third)
        )

        assertEquals(1f, updated.currentChapterReadingProgressMap[second]!!, 0.0001f)
        assertEquals(1f, updated.maxChapterReadingProgressMap[second]!!, 0.0001f)
        assertEquals(0.41666666f, updated.readingProgress, 0.0001f)
    }

    @Test
    fun markReadThroughKeepsExistingProgressAndMarksTheWholeRange() {
        val updated = readingData(0.4f).copyWithMarkedChaptersAsRead(
            chapterIds = listOf(first, second),
            allChapterIds = listOf(first, second, third)
        )

        assertEquals(1f, updated.currentChapterReadingProgressMap[first]!!, 0.0001f)
        assertEquals(1f, updated.currentChapterReadingProgressMap[second]!!, 0.0001f)
        assertEquals(2f / 3f, updated.readingProgress, 0.0001f)
    }

    @Test
    fun unknownChapterIdsDoNotChangeReadingData() {
        val original = readingData(0.4f)
        val updated = original.copyWithMarkedChaptersAsRead(
            chapterIds = listOf(Identifier.Chapter("test", "unknown")),
            allChapterIds = listOf(first)
        )

        assertEquals(original, updated)
    }
}
