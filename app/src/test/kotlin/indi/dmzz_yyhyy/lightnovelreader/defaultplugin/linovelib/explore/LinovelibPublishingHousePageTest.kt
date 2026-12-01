package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.explore

import com.github.michaelbull.result.getError
import indi.dmzz_yyhyy.lightnovelreader.data.explore.normalizeMultiChoiceSelection
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import io.nightfish.lightnovelreader.api.web.OptionValues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LinovelibPublishingHousePageTest {
    private val defaultUrl = LinovelibFilterUrl.Default.toAbsoluteUrl()
    private val metadataUrl = LinovelibFilterUrl.Metadata.toAbsoluteUrl()
    private val filterDocument by lazy {
        Jsoup.parse(
            checkNotNull(javaClass.getResource("/linovelib/explore/filter-page.html")).readText(),
            LinovelibConstants.FILTER_BASE_URL
        )
    }

    @Test
    fun parserReadsRealFilterAttributesCommentedPublishingHousesBooksAndPagination() {
        val page = LinovelibFilterPageParser.parse(filterDocument, metadataUrl)

        assertEquals(
            listOf(
                "文库地区",
                "出版社",
                "作品主题",
                "排序方式",
                "是否动画",
                "作品字数",
                "写作状态"
            ),
            page.filters.map { it.title }
        )
        assertEquals(
            listOf("所有文库", "电击文库", "富士见文库", "MF文库J"),
            page.filters.single { it.title == "出版社" }.options.map { it.title }
        )
        assertEquals(4, page.filters.single { it.title == "作品主题" }.maxSelections)
        assertEquals(listOf("7001", "7002", "7003"), page.bookIds)
        val firstBook = page.books.first()
        assertEquals("筛选小说一", firstBook.title)
        assertEquals("作者一", firstBook.author)
        assertEquals("列表页已经提供的简介。", firstBook.description)
        assertEquals(listOf("奇幻", "冒险"), firstBook.tags)
        assertEquals(2_154_000, firstBook.wordCount)
        assertEquals(
            "${LinovelibConstants.FILTER_BASE_URL}/files/article/image/7/7001/7001s.jpg",
            firstBook.coverUrl
        )
        assertEquals(LocalDateTime.MIN, firstBook.lastUpdated)
        val secondBook = page.books[1]
        assertEquals("作者二", secondBook.author)
        assertEquals("电击文库", secondBook.publishingHouse)
        assertEquals(LocalDateTime.of(2026, 10, 20, 13, 42, 5), secondBook.lastUpdated)
        assertEquals(325_000, secondBook.wordCount)
        assertEquals("包含更新时间的列表摘要。", secondBook.description)
        assertTrue(secondBook.isComplete)
        assertEquals(0, page.books[2].wordCount)
        assertEquals(LocalDateTime.MIN, page.books[2].lastUpdated)
        assertTrue(page.hasNextPage)
    }

    @Test
    fun filterUrlSupportsMultipleThemesAndPublishingHouseRegionDependency() {
        assertTrue(LinovelibConstants.isFilterSiteUrl(metadataUrl))
        listOf(
            "http://www.bilinovel.net/wenku/",
            "https://www.bilinovel.net:8443/wenku/",
            "https://user@www.bilinovel.net/wenku/",
            "https://www.bilinovel.net.example.com/wenku/",
            "${LinovelibConstants.BASE_URL}/wenku/"
        ).forEach { assertFalse(it, LinovelibConstants.isFilterSiteUrl(it)) }
        val multiThemeUrl = LinovelibFilterUrl.parse(
            "${LinovelibConstants.FILTER_BASE_URL}/wenku/lastupdate_64-48-63_0_0_0_0_0_0_4_0.html"
        )!!
        assertEquals("64-48-63", multiThemeUrl.parameters[0])
        assertEquals(4, multiThemeUrl.page)

        val publishingHouseOption = LinovelibFilterUrl.Metadata.withValue(
            key = LinovelibFilterKey.Parameter(
                LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX
            ),
            value = "1",
            relatedRegion = "1"
        )
        assertEquals(
            "${LinovelibConstants.FILTER_BASE_URL}/wenku/lastupdate_0_0_0_1_1_0_0_1_0.html",
            LinovelibFilterUrl.Default.withPage(3)
                .withOption(
                    LinovelibFilterKey.Parameter(
                        LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX
                    ),
                    publishingHouseOption
                )
                .toAbsoluteUrl()
        )
    }

    @Test
    fun dataSourceSelectsEntryPublishingHouseAndItsJapaneseRegion() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            requestedUrls += url
            if (url == metadataUrl) filterDocument else resultDocument(url, listOf("7101"))
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)

        val result = dataSource.loadFilteredPage(1, OptionValues.Empty)
        val initialUrl = dataSource.loadFilterOptions().initialUrl

        assertEquals(listOf("7101"), result.bookIds)
        assertEquals(dataSource.urlKey, dataSource.filters.single().key)
        assertEquals("1", initialUrl.parameters[LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX])
        assertEquals("1", initialUrl.parameters[LinovelibFilterUrl.REGION_PARAMETER_INDEX])
        assertTrue(
            requestedUrls.contains(
                "${LinovelibConstants.FILTER_BASE_URL}/wenku/lastupdate_0_0_0_1_1_0_0_1_0.html"
            )
        )
    }

    @Test
    fun changingPublishingHouseCanReturnToAllPublishingHouses() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            requestedUrls += url
            if (url == metadataUrl) filterDocument else resultDocument(url, listOf("7101"))
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val initialUrl = dataSource.loadFilterOptions().initialUrl
        val houseKey = LinovelibFilterKey.Parameter(LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX)
        val group = cache.getMetadata().filters.single { it.key == houseKey }
        val all = group.options.single { it.title == "所有文库" }
        val reset = initialUrl.withOption(houseKey, all.url)
        dataSource.loadFilteredPage(1, OptionValues.Empty.with(dataSource.urlKey, LinovelibFilterPageDataSource.Selection(reset)))

        assertEquals(defaultUrl, requestedUrls.last())
        assertEquals("0", reset.parameters[LinovelibFilterUrl.REGION_PARAMETER_INDEX])

        val fujimi = group.options.single { it.title == "富士见文库" }
        val selected = reset.withOption(houseKey, fujimi.url)
        assertEquals("1", selected.parameters[LinovelibFilterUrl.REGION_PARAMETER_INDEX])
    }

    @Test
    fun changingRegionClearsPublishingHouseSelection() = runBlocking {
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            if (url == metadataUrl) filterDocument else resultDocument(url, listOf("7101"))
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val initialUrl = dataSource.loadFilterOptions().initialUrl
        val regionKey = LinovelibFilterKey.Parameter(LinovelibFilterUrl.REGION_PARAMETER_INDEX)
        val otherRegion = cache.getMetadata().filters.single { it.key == regionKey }
            .options.single { it.title == "华文轻小说" }
        val url = initialUrl.withOption(regionKey, otherRegion.url)

        assertEquals("0", url.parameters[LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX])
        assertEquals("0", url.parameters[LinovelibFilterUrl.TYPE_PARAMETER_INDEX])
    }

    @Test
    fun themeFilterSelectsAtMostFourThemesInWebsiteOrder() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            requestedUrls += url
            if (url == metadataUrl) filterDocument else resultDocument(url, listOf("7101"))
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val initialUrl = dataSource.loadFilterOptions().initialUrl
        val group = cache.getMetadata().filters.single { it.maxSelections > 1 }
        val choices = group.options.associate { it.title to it.url.valueFor(group.key) }
        val selected = normalizeMultiChoiceSelection(
            selection = setOf("转生", "校园", "百合", "后宫", "恋爱").mapTo(mutableSetOf(), choices::getValue),
            choices = choices.values.toList(),
            defaultChoice = LinovelibFilterUrl.Default.valueFor(group.key),
            maxSelections = group.maxSelections
        )

        assertEquals(listOf("64", "48", "63", "27"), selected.toList())
        val url = initialUrl.withValue(group.key, selected.joinToString("-"))
        dataSource.loadFilteredPage(1, OptionValues.Empty.with(dataSource.urlKey, LinovelibFilterPageDataSource.Selection(url)))

        assertEquals(
            "${LinovelibConstants.FILTER_BASE_URL}/wenku/lastupdate_64-48-63-27_0_0_1_1_0_0_1_0.html",
            requestedUrls.last()
        )
    }

    @Test
    fun loadsEachPageForTheSameFilterSnapshot() = runBlocking {
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            when {
                url == metadataUrl -> filterDocument
                LinovelibFilterUrl.parse(url)?.page == 1 ->
                    resultDocument(url, listOf("7201", "7202"), hasNextPage = true)
                else -> resultDocument(url, listOf("7202", "7203"))
            }
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val first = dataSource.loadFilteredPage(1, OptionValues.Empty)
        val second = dataSource.loadFilteredPage(2, OptionValues.Empty)

        assertEquals(listOf("7201", "7202"), first.bookIds)
        assertTrue(first.hasNextPage)
        assertEquals(listOf("7202", "7203"), second.bookIds)
        assertFalse(second.hasNextPage)
    }

    @Test
    fun paginationFailureKeepsLoadedBooksAndReportsError() = runBlocking {
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            when {
                url == metadataUrl -> filterDocument
                LinovelibFilterUrl.parse(url)?.page == 1 ->
                    resultDocument(url, listOf("7251", "7252"), hasNextPage = true)
                else -> error("pagination failed")
            }
        })
        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val first = dataSource.loadFilteredPage(1, OptionValues.Empty)
        val error = dataSource.loadPage("2", OptionValues.Empty).getError()

        assertEquals(listOf("7251", "7252"), first.bookIds)
        assertEquals("pagination failed", error?.throwable?.message)
    }

    @Test
    fun metadataAndResultsAreCachedForTenMinutes() = runBlocking {
        var now = 0L
        var loads = 0
        var regionTitle = "初始地区"
        val cache = LinovelibFilterPageCache(
            loadDocument = { url ->
                loads++
                if (url == metadataUrl) filterDocument.clone().apply {
                    checkNotNull(selectFirst(".jsTag[data-filter-type=rgroupid][data-filter-value=1]")).text(regionTitle)
                } else resultDocument(url, listOf("7301"))
            },
            currentTimeMillis = { now }
        )
        val selectedUrl = LinovelibFilterUrl.Metadata.withValue(
            key = LinovelibFilterKey.Parameter(
                LinovelibFilterUrl.PUBLISHING_HOUSE_PARAMETER_INDEX
            ),
            value = "1",
            relatedRegion = "1"
        )

        val dataSource = LinovelibFilterPageDataSource("电击文库", cache)
        val selected = OptionValues.Empty.with(dataSource.urlKey, LinovelibFilterPageDataSource.Selection(selectedUrl))
        dataSource.loadFilteredPage(1, selected)
        val initialDefinitions = dataSource.filters
        dataSource.loadFilteredPage(1, selected)
        assertEquals(2, loads)
        assertEquals(initialDefinitions, dataSource.filters)

        now += LinovelibFilterPageCache.DEFAULT_CACHE_DURATION_MILLIS + 1
        regionTitle = "过期重开后的地区"
        dataSource.loadFilteredPage(1, selected)
        assertEquals(4, loads)
        val renewedDefinitions = dataSource.filters
        assertFalse(initialDefinitions == renewedDefinitions)
        assertTrue(dataSource.loadFilterOptions().groups.any { group -> group.options.any { it.title == regionTitle } })

        regionTitle = "下拉刷新后的地区"
        dataSource.invalidateResultCache(selected)
        dataSource.loadFilteredPage(1, selected)
        assertEquals(6, loads)
        assertFalse(renewedDefinitions == dataSource.filters)
        assertTrue(dataSource.loadFilterOptions().groups.any { group -> group.options.any { it.title == regionTitle } })
        assertEquals(dataSource.urlKey, dataSource.filters.single().key)
    }

    @Test
    fun refreshingCurrentCombinationInvalidatesAllItsCachedPagesOnly() = runBlocking {
        val loads = mutableMapOf<String, Int>()
        val cache = LinovelibFilterPageCache(loadDocument = { url ->
            loads[url] = loads.getOrDefault(url, 0) + 1
            resultDocument(url, listOf("7401"))
        })
        val current = LinovelibFilterUrl.Default.withValue(
            LinovelibFilterKey.Parameter(0),
            "64"
        )
        val other = LinovelibFilterUrl.Default.withValue(
            LinovelibFilterKey.Parameter(0),
            "48"
        )
        val currentPageOne = current.withPage(1).toAbsoluteUrl()
        val currentPageTwo = current.withPage(2).toAbsoluteUrl()
        val otherPageOne = other.withPage(1).toAbsoluteUrl()

        cache.getPage(current.withPage(1))
        cache.getPage(current.withPage(2))
        cache.getPage(other)
        cache.invalidateResultCache(current)
        cache.getPage(current.withPage(1))
        cache.getPage(current.withPage(2))
        cache.getPage(other)

        assertEquals(2, loads[currentPageOne])
        assertEquals(2, loads[currentPageTwo])
        assertEquals(1, loads[otherPageOne])
    }

    @Test
    fun requestFailureIsReportedWithoutHomepageFallback() = runBlocking {
        val dataSource = LinovelibFilterPageDataSource(
            initialPublishingHouse = "电击文库",
            pageCache = LinovelibFilterPageCache(
                loadDocument = { error("request failed") }
            )
        )

        val error = dataSource.loadPage(null, OptionValues.Empty).getError()

        assertEquals("request failed", error?.throwable?.message)
        assertTrue(dataSource.filters.isEmpty())
    }

    @Test
    fun parserRejectsCloudflareVerificationPage() {
        val verificationDocument = Jsoup.parse(
            """
            <!doctype html>
            <html lang="en">
            <head><title>Just a moment...</title></head>
            <body>Performing security verification</body>
            </html>
            """.trimIndent(),
            LinovelibConstants.FILTER_BASE_URL
        )

        assertThrows(IllegalStateException::class.java) {
            LinovelibFilterPageParser.parse(verificationDocument, metadataUrl)
        }
        assertThrows(IllegalStateException::class.java) {
            LinovelibFilterPageParser.parse(Jsoup.parse("<body>服务暂不可用</body>"), metadataUrl)
        }
        val emptyPage = LinovelibFilterPageParser.parse(resultDocument(defaultUrl, emptyList()), defaultUrl)
        assertTrue(emptyPage.books.isEmpty())
        assertFalse(emptyPage.hasNextPage)
    }

    @Test
    fun cancellationIsNotSwallowed() {
        val dataSource = LinovelibFilterPageDataSource(
            initialPublishingHouse = "电击文库",
            pageCache = LinovelibFilterPageCache(
                loadDocument = { throw CancellationException("cancelled") }
            )
        )

        assertThrows(CancellationException::class.java) {
            runBlocking {
                dataSource.loadPage(null, OptionValues.Empty)
            }
        }
    }

    private fun resultDocument(
        pageUrl: String,
        bookIds: List<String>,
        hasNextPage: Boolean = false
    ): Document {
        val currentUrl = checkNotNull(LinovelibFilterUrl.parse(pageUrl))
        val books = bookIds.joinToString("\n") { bookId ->
            """
            <li class="book-li">
                <a class="book-layout" href="${LinovelibConstants.FILTER_BASE_URL}/novel/$bookId.html">
                    <h4 class="book-title">小说 $bookId</h4>
                </a>
            </li>
            """.trimIndent()
        }
        val pagination = if (hasNextPage) {
            """
            <div class="pagelink">
                <a class="next" href="${currentUrl.withPage(currentUrl.page + 1).toAbsoluteUrl()}">下一页</a>
            </div>
            """.trimIndent()
        } else {
            ""
        }
        return Jsoup.parse(
            """
            <!doctype html>
            <html lang="zh-CN">
            <body>
                <ol class="book-ol">$books</ol>
                $pagination
            </body>
            </html>
            """.trimIndent(),
            LinovelibConstants.FILTER_BASE_URL
        )
    }
}
