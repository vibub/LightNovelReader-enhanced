package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.search

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book.LinovelibWebsiteDataSource
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.LinovelibJsoup
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.linovelibUserMessage
import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.web.BookPageResult
import io.nightfish.lightnovelreader.api.web.OptionValues
import io.nightfish.lightnovelreader.api.web.PageBook
import io.nightfish.lightnovelreader.api.web.search.SearchProvider
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder

data class LinovelibWebSearchRequest(val id: Long, val keyword: String, val page: Int = 1)

data class LinovelibWebSearchPage(
    val books: List<BookInformation>,
    val totalCount: Int?,
    val page: Int,
    val hasNextPage: Boolean
)

class LinovelibSearchProvider(
    private val jsoup: LinovelibJsoup,
    private val websiteDataSource: LinovelibWebsiteDataSource,
    private val resources: Resources
) : SearchProvider {
    @Composable
    override fun getSearchTip(settings: OptionValues) = stringResource(R.string.explore_search_title_hint)

    /** null 表示尚未识别到当前页结果，不能把验证页或其他页当成空结果。 */
    fun parseWebSearchPage(request: LinovelibWebSearchRequest, url: String, html: String): LinovelibWebSearchPage? {
        val address = parseSearchAddress(url)
        val submittedResult = LinovelibConstants.isDesktopPageUrl(url) &&
            runCatching { URI(url).run { rawPath in listOf("/S6/", "/S6") && rawQuery == null } }.getOrDefault(false)
        if (address == null && (!submittedResult || request.page != 1)) return null
        if (address != null && (address.first != request.keyword || address.second != request.page)) return null
        val document = Jsoup.parse(html, url)
        val text = document.body().text()
        val summary = Regex(
            """共\s*(?:搜索|搜尋)\s*到\s*(\d+)\s*[部本]\s*[与與]\s*[“"'「『](.*?)[”"'」』]\s*(?:相关|相關)\s*(?:结果|結果)"""
        ).find(text)
        if (submittedResult && summary == null) return null
        if (summary != null && summary.groupValues[2] != request.keyword) return null
        val resultCount = summary?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("(?:相关共有|相關共有|共有?|总共|總共)\\s*(\\d+)\\s*(?:[条條][记記][录錄]|本[书書]|[个個][结結]果)")
                .find(text)?.groupValues?.get(1)?.toIntOrNull()
        val hasEmptyMessage = document.select(".no-result, .no-results, .search-empty").any {
            it.text().contains("没有找到") || it.text().contains("沒有找到") || it.text().contains("未找到")
        }
        val pager = document.select(".pagelink, .pagination, .pages, .page")
        val pageStatsPattern = Regex("(\\d+)\\s*/\\s*(\\d+)")
        val pageStats = pager.select("*").firstNotNullOfOrNull {
            pageStatsPattern.matchEntire(it.ownText().trim())
        }
        val currentPage = pager.select(".pagenow, .current, .active, strong")
            .firstNotNullOfOrNull { it.text().trim().toIntOrNull() }
            ?: pageStats?.groupValues?.get(1)?.toIntOrNull()
            ?: request.page
        if (currentPage != request.page) return null
        if (resultCount == 0 || hasEmptyMessage) {
            return LinovelibWebSearchPage(emptyList(), resultCount, currentPage, false)
        }
        val containers = document.select(".search-result-list, .search-result, .search-results")
            .ifEmpty { document.select(".book-img-text, .book-ol-normal") }
        if (resultCount == null && containers.isEmpty()) return null
        val results = if (containers.isEmpty()) document else Jsoup.parseBodyFragment(
            containers.joinToString("") { it.outerHtml() }, url
        )
        val books = websiteDataSource.parseSearchBooks(results).takeIf { it.isNotEmpty() } ?: return null
        val linkedPages = document.select("a[href]").mapNotNull { link ->
            parseSearchAddress(link.absUrl("href"))?.takeIf { it.first == request.keyword }?.second
        }
        val totalPages = pageStats?.groupValues?.get(2)?.toIntOrNull()
            ?: maxOf(
                linkedPages.maxOrNull() ?: 1,
                resultCount?.let { ((it.toLong() + PAGE_SIZE - 1) / PAGE_SIZE).toInt() } ?: 1
            )
        return LinovelibWebSearchPage(
            books = books,
            totalCount = resultCount,
            page = currentPage,
            hasNextPage = currentPage == request.page && request.page < totalPages
        )
    }

    override suspend fun loadPage(
        keyword: String,
        settings: OptionValues,
        filters: OptionValues,
        cursor: String?
    ): Result<BookPageResult, WebRequestError> {
        val query = keyword.trim()
        if (query.isEmpty()) return Ok(BookPageResult.Page(emptyList(), null))
        val page = cursor?.toIntOrNull() ?: 1
        val request = LinovelibWebSearchRequest(0, query, page)
        val url = LinovelibConstants.desktopSearchRequestUrl(query, page)
        return try {
            val document = jsoup.getDocument(
                url = url,
                referer = LinovelibConstants.BASE_URL,
                retryTime = 0,
                userAgentMode = LinovelibJsoup.UserAgentMode.Desktop,
                requestIntent = LinovelibJsoup.RequestIntent.UserInitiated
            )
            val result = parseWebSearchPage(request, url, document.outerHtml())
                ?: error("Linovelib 未返回可识别的搜索结果")
            Ok(result.toBookPage())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Err(webSearchError(error))
        }
    }

    internal fun webSearchError(error: Exception) = WebRequestError(
        resources.getString(R.string.search_error_title),
        error.linovelibUserMessage(resources) ?: resources.getString(R.string.linovelib_search_load_failed),
        error
    )

    companion object {
        private const val PAGE_SIZE = 20

        private fun parseSearchAddress(url: String): Pair<String, Int>? = runCatching {
            if (!LinovelibConstants.isDesktopPageUrl(url)) return null
            val uri = URI(url)
            if (uri.rawPath in listOf("/S6/", "/S6")) {
                val parameters = uri.rawQuery?.split('&')?.map { pair ->
                    val parts = pair.split('=', limit = 2)
                    URLDecoder.decode(parts[0], Charsets.UTF_8.name()) to
                        URLDecoder.decode(parts.getOrElse(1) { "" }, Charsets.UTF_8.name())
                } ?: return null
                val keywords = parameters.filter { it.first == "searchkey" }
                val pages = parameters.filter { it.first == "page" }
                if (keywords.size != 1 || pages.size != 1) return null
                val keyword = keywords.single().second.takeIf { it.isNotBlank() } ?: return null
                val page = pages.single().second.toIntOrNull()?.takeIf { it > 0 } ?: return null
                return keyword to page
            }
            val match = Regex("/(?:S6|search)/([^/]+)_(\\d+)\\.html").matchEntire(uri.rawPath) ?: return null
            val keyword = URLDecoder.decode(match.groupValues[1].replace("+", "%2B"), Charsets.UTF_8.name())
            val page = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
            keyword to page
        }.getOrNull()
    }
}

// 分页列表直接使用网页摘要，不把摘要写进书籍详情缓存。
internal fun LinovelibWebSearchPage.toBookPage() = BookPageResult.Page(
    books = books.map { PageBook(it.id, Ok(it)) },
    nextCursor = (page + 1).toString().takeIf { hasNextPage && books.isNotEmpty() }
)
