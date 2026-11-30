package indi.dmzz_yyhyy.lightnovelreader.data.web.proxy

import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.onOk
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import io.nightfish.lightnovelreader.api.web.WebDataSourcePriority

class ProxyCachedWebBookDataSource(
    override val proxiedWebBookDataSource: ProxyWebBookDataSource
) : ProxyWebBookDataSource {
    private inline fun <reified T : Any> getOrCache(
        key: String,
        block: () -> Result<T, WebRequestError>
    ): Result<T, WebRequestError> {
        val cache = origin.cache ?: return block()
        val cacheKey = key.hashCode()
        val value = cache.getCache<T>(cacheKey) ?: return block().onOk { cache.cache(cacheKey, it) }
        return Ok(value)
    }

    override suspend fun getBookInformation(id: Identifier.Book, priority: WebDataSourcePriority) =
        getOrCache(webRequestKey("book_information", id)) {
            proxiedWebBookDataSource.getBookInformation(id, priority)
        }

    override suspend fun getBookVolumes(id: Identifier.Book, priority: WebDataSourcePriority) =
        getOrCache(webRequestKey("book_volumes", id)) {
            proxiedWebBookDataSource.getBookVolumes(id, priority)
        }

    override suspend fun getChapterContent(
        chapterId: Identifier.Chapter,
        bookId: Identifier.Book,
        priority: WebDataSourcePriority
    ) = getOrCache(webRequestKey("chapter_content", chapterId, bookId)) {
        proxiedWebBookDataSource.getChapterContent(chapterId, bookId, priority)
    }
}

/** 区分请求类型，并用长度划分完整标识符，避免 ID 含分隔符时产生歧义。 */
internal fun webRequestKey(method: String, vararg ids: Identifier): String = buildString {
    append(method)
    ids.forEach { id ->
        val value = id.toString()
        append(':')
        append(value.length)
        append(':')
        append(value)
    }
}
