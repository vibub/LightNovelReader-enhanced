package indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.flip

import androidx.compose.runtime.snapshots.Snapshot
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.get
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.MutableReaderScreenUiState
import indi.dmzz_yyhyy.lightnovelreader.ui.book.reader.content.ChapterContentUiState
import io.nightfish.lightnovelreader.api.content.component.data.AbstractContentComponentData
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipPageContentStateTest {
    @Test
    fun chapterContentIsPublishedWithItsComponents() {
        val uiState = MutableReaderScreenUiState()
        val components = emptyList<AbstractContentComponentData>()
        val content = ChapterContentUiState(
            id = Identifier.Chapter("test", "chapter-b"),
            title = "Chapter B",
            content = components,
            sourceContent = buildJsonObject {},
            prevChapter = null,
            nextChapter = null
        )
        var observedPublication = false
        var observedIncompleteState = false
        val observer = Snapshot.registerApplyObserver { _, _ ->
            val published = uiState.currentChapterContent?.get()
            if (published?.id == content.id) {
                observedPublication = true
                if (published.content !== components) {
                    observedIncompleteState = true
                }
            }
        }

        try {
            uiState.currentChapterContent = Ok(content)
            Snapshot.sendApplyNotifications()
        } finally {
            observer.dispose()
        }

        assertTrue(observedPublication)
        assertFalse(observedIncompleteState)
        assertEquals(content, uiState.currentChapterContent?.get())
    }
}
