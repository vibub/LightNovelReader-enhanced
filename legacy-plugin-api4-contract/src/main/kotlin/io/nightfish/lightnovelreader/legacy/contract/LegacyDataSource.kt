package io.nightfish.lightnovelreader.legacy.contract

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 新旧类加载器之间传递的纯数据契约；本包不依赖任何宿主或旧 SDK API 类型。
 * 时间使用 ISO-8601 字符串，避免 java.time 脱糖类型跨类加载器时出现身份差异。
 */
data class LegacyDataSource(
    val namespace: String,
    val id: String,
    val name: String,
    val provider: String,
    val permits: Int,
    val imageHeaders: Map<String, String>,
    val offline: StateFlow<Boolean>,
    val checkOffline: suspend () -> Boolean,
    val onLoad: () -> Unit,
    val explorePages: List<LegacyExplorePage>,
    val search: (type: String, keyword: String) -> Flow<LegacySearchEvent>,
    val suggestions: (history: List<String>, keyword: String) -> List<String>,
    val bookInformation: suspend (bookId: String) -> LegacyResult<LegacyBookInformation>,
    val bookVolumes: suspend (bookId: String) -> LegacyResult<LegacyBookVolumes>,
    val chapterContent: suspend (chapterId: String, bookId: String) -> LegacyResult<LegacyChapterContent>
)

data class LegacySearchEvent(
    val kind: Kind,
    val bookId: String? = null,
    val message: String? = null
) {
    enum class Kind { SINGLE_BOOK, MULTIPLE_BOOK, ERROR, END, EMPTY }
}

data class LegacyExplorePage(val id: String, val title: String, val rows: () -> Flow<List<LegacyExploreRow>>)
data class LegacyExploreRow(val title: String, val books: List<LegacyExploreBook>)
data class LegacyExploreBook(val id: String, val title: String, val author: String, val coverUri: String)

data class LegacyResult<T>(val value: T? = null, val error: LegacyRequestError? = null) {
    init { require((value == null) xor (error == null)) }
}
data class LegacyRequestError(val title: String, val message: String, val causeMessage: String? = null)
data class LegacyWordCount(val count: Int, val unit: String?)
data class LegacyBookInformation(
    val id: String,
    val title: String,
    val subtitle: String,
    val coverUri: String,
    val author: String,
    val description: String,
    val tags: List<String>,
    val publishingHouse: String,
    val wordCount: LegacyWordCount,
    val lastUpdated: String,
    val isComplete: Boolean
)
data class LegacyBookVolumes(val bookId: String, val volumes: List<LegacyVolume>)
data class LegacyVolume(val id: String, val title: String, val chapters: List<LegacyChapterInformation>)
data class LegacyChapterInformation(val id: String, val title: String)
data class LegacyChapterContent(
    val id: String,
    val title: String,
    /** 保留旧 ContentBuilder 生成的原始 JSON 字符串，边界不载入任何版本的 JsonObject 类。 */
    val contentJson: String,
    val previousChapterId: String?,
    val nextChapterId: String?
)
