package indi.dmzz_yyhyy.lightnovelreader.ui.book.detail

import io.nightfish.lightnovelreader.api.identifier.Identifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingEntryTest {
    private val firstChapter = Identifier.Chapter("test", "chapter-1")
    private val savedChapter = Identifier.Chapter("test", "chapter-12")

    @Test
    fun nullChapterIdIsNotAReadingRecord() {
        assertFalse(hasReadingRecord(null))
    }

    @Test
    fun existingChapterIdIsAReadingRecord() {
        assertTrue(hasReadingRecord(savedChapter))
    }

    @Test
    fun existingRecordResumesSavedChapterAndProgress() {
        assertEquals(
            ReadingEntry(savedChapter, restoreProgress = true),
            resolveReadingEntry(lastReadChapterId = savedChapter, firstChapterId = firstChapter)
        )
    }

    @Test
    fun missingRecordStartsFirstChapterWithoutRestoringProgress() {
        assertEquals(
            ReadingEntry(firstChapter, restoreProgress = false),
            resolveReadingEntry(lastReadChapterId = null, firstChapterId = firstChapter)
        )
    }

    @Test
    fun missingRecordAndCatalogProduceNoEntry() {
        assertNull(resolveReadingEntry(lastReadChapterId = null, firstChapterId = null))
    }
}
