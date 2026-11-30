package indi.dmzz_yyhyy.lightnovelreader.data.local.legacy

import kotlinx.serialization.Serializable

@Serializable
data class ChapterContentEntity(
    val id: String,
    val title: String,
    val content: String,
    val prevChapter: String? = null,
    val nextChapter: String = "",
    private val lastChapter: String? = null,
    val sourceId: Int = -1,
    val bookId: String = ""
) {
    val previousChapter: String get() = prevChapter ?: lastChapter.orEmpty()
}
