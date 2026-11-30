package indi.dmzz_yyhyy.lightnovelreader.ui.book.reader

import io.nightfish.lightnovelreader.api.book.UserReadingData
import io.nightfish.lightnovelreader.api.identifier.Identifier
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderReadingProgressTest {
    @Test
    fun bookProgressIncludesTheCurrentChapterSnapshot() {
        val previousChapter = Identifier.Chapter("test", "chapter-1")
        val currentChapter = Identifier.Chapter("test", "chapter-2")
        val readingData = UserReadingData(
            id = Identifier.Book("test", "book"),
            maxChapterReadingProgressMap = mapOf(previousChapter to 0.5f)
        )

        val updated = readingData.copyWithUpdatedBookReadingProgress(
            chapterId = currentChapter,
            progress = 1f,
            totalChapterCount = 2
        )

        assertEquals(0.75f, updated.readingProgress, 0.0001f)
        assertEquals(1f, updated.maxChapterReadingProgressMap[currentChapter]!!, 0.0001f)
    }
}
