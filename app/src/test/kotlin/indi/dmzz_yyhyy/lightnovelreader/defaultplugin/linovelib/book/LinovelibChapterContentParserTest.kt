package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book

import io.nightfish.lightnovelreader.api.content.component.SimpleTextStyleRange
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinovelibChapterContentParserTest {
    @Test
    fun parseKeepsRubyAboveBaseInsteadOfAppendingAnnotation() {
        val result = parse("""
            <div id="TextContent"><p>『不，上校，<ruby>阻电扰乱型<rt>Eintagsfliege</rt></ruby>要降落了！』</p></div>
        """.trimIndent())
        assertEquals(
            listOf(LinovelibChapterContentParser.Part.Text(
                "『不，上校，阻电扰乱型要降落了！』",
                listOf(SimpleTextStyleRange(6, 11, rubyText = "Eintagsfliege"))
            )), result.parts
        )
    }

    @Test
    fun parseKeepsRepeatedRubyAndIgnoresFallbackParentheses() {
        val result = parse("""
            <div id="TextContent"><p> <ruby>六<rp>（</rp><rt>一</rt><rp>）</rp>四<rt>二</rt></ruby> </p><p><ruby><b>地图Ｃ</b><rt>坐标</rt></ruby></p></div>
        """.trimIndent())
        assertEquals(
            listOf(LinovelibChapterContentParser.Part.Text(
                "六四\n\n地图Ｃ",
                listOf(
                    SimpleTextStyleRange(0, 1, rubyText = "一"),
                    SimpleTextStyleRange(1, 2, rubyText = "二"),
                    SimpleTextStyleRange(4, 7, fontWeight = 700),
                    SimpleTextStyleRange(4, 7, rubyText = "坐标")
                )
            )), result.parts
        )
    }

    @Test
    fun parseKeepsBaseWhenRubyAnnotationIsEmpty() {
        val result = parse("""
            <div id="TextContent"><p><ruby>正文<rt> </rt></ruby><ruby>无注音</ruby></p></div>
        """.trimIndent())
        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("正文无注音")), result.parts)
    }

    @Test
    fun parseKeepsDomOrderWhenNoOrderSignal() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一段</p>
                    <p>第二段</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(listOf("第一段", "第二段"), result.paragraphs())
    }

    @Test
    fun parseRestoresInlineStyleOrder() {
        val result = parse(
            """
                <div id="TextContent">
                    <p style="order: 2">第二段</p>
                    <p style="order: 1">第一段</p>
                    <p style="order: 3">第三段</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(listOf("第一段", "第二段", "第三段"), result.paragraphs())
    }

    @Test
    fun parseRestoresDataOrder() {
        val result = parse(
            """
                <div id="TextContent">
                    <p data-order="20">第二段</p>
                    <p data-order="10">第一段</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(listOf("第一段", "第二段"), result.paragraphs())
    }

    @Test
    fun parseDoesNotReturnDomOrderWhenOrderSignalIsIncomplete() {
        val result = parse(
            """
                <div id="TextContent">
                    <p style="order: 2">第二段</p>
                    <p>第一段</p>
                </div>
            """.trimIndent()
        )

        assertNotNull(result.warning)
        assertTrue(result.parts.isEmpty())
    }

    @Test
    fun parseKeepsTextAroundImage() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>图片前<img src="/img.jpg">图片后</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text("图片前"),
                LinovelibChapterContentParser.Part.Image("https://www.linovelib.com/img.jpg"),
                LinovelibChapterContentParser.Part.Text("图片后")
            ),
            result.parts
        )
    }

    @Test
    fun parseKeepsBoldStyleRange() {
        val result = parse(
            """
                <div id="TextContent">
                    <p><b>加粗标题 </b>普通正文<strong>强调</strong></p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text(
                    text = "加粗标题 普通正文强调",
                    styleRanges = listOf(
                        SimpleTextStyleRange(start = 0, end = 5, fontWeight = 700),
                        SimpleTextStyleRange(start = 9, end = 11, fontWeight = 700)
                    )
                )
            ),
            result.parts
        )
    }

    @Test
    fun parseKeepsInlineStyleRangeAfterTrimming() {
        val result = parse(
            """
                <div id="TextContent">
                    <p><b>标题 </b></p>
                </div>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text(
                    text = "标题",
                    styleRanges = listOf(SimpleTextStyleRange(start = 0, end = 2, fontWeight = 700))
                )
            ),
            result.parts
        )
    }

    @Test
    fun parseFiltersNoisePerParagraph() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>正文</p>
                    <p>最新网址：example.com，请收藏</p>
                    <p>后续正文</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(listOf("正文", "后续正文"), result.paragraphs())
    }

    @Test
    fun parseRestoresProblemShapeWhenOrderSignalExists() {
        val result = parse(
            """
                <div id="TextContent">
                    <p style="order: 1">「呃，outcome……吗？拼法是……」</p>
                    <p style="order: 3">前往打工书店的途中──</p>
                    <p style="order: 2">我小声念出来，然后翻开单字卡。</p>
                </div>
            """.trimIndent()
        )

        val texts = result.paragraphs()
        assertEquals(
            listOf(
                "「呃，outcome……吗？拼法是……」",
                "我小声念出来，然后翻开单字卡。",
                "前往打工书店的途中──"
            ),
            texts
        )
        assertTrue(
            texts.indexOf("我小声念出来，然后翻开单字卡。") ==
                texts.indexOf("「呃，outcome……吗？拼法是……」") + 1
        )
    }

    @Test
    fun parseRestoresLinovelibSeededOrder() {
        val result = parse(
            """
                <div id="TextContent">
                    ${problemParagraphs()}
                </div>
            """.trimIndent(),
            chapterId = "225115"
        )

        val texts = result.paragraphs()
        assertNull(result.warning)
        assertEquals("「呃，outcome……吗？拼法是……」", texts[19])
        assertEquals("我小声念出来，然后翻开单字卡。", texts[20])
        assertTrue(texts.indexOf("前往打工书店的途中──") > 20)
    }

    @Test
    fun parseRestoresLinovelibSeededOrderWithPagedChapterId() {
        val result = parse(
            """
                <div id="TextContent">
                    ${problemParagraphs()}
                </div>
            """.trimIndent(),
            chapterId = "225115_2"
        )

        val texts = result.paragraphs()
        assertNull(result.warning)
        assertEquals("「呃，outcome……吗？拼法是……」", texts[19])
        assertEquals("我小声念出来，然后翻开单字卡。", texts[20])
        assertTrue(texts.indexOf("前往打工书店的途中──") > 20)
    }

    @Test
    fun parseUsesChapterLogRulesWithoutMovingNestedParagraphsOrImages() {
        val opening = (1..20).map { "开头$it" }
        val version = "ab-4d04f64ed31b2f8612d2adee"
        val result = parse(
            """
                <div id="TextContent">
                    ${opening.joinToString("") { "<p>$it</p>" }}
                    <p>正文乙</p>
                    <p>正文甲</p>
                    <img src="/img.jpg">
                    <p>正文戊</p>
                    <div><p>内嵌文字</p></div>
                    <p><br></p>
                    <p>正文丁</p>
                    <p>正文丙</p>
                    <p>正文己</p>
                </div>
                <script src="/scripts/chapterlog.js?v=$version"></script>
            """.trimIndent(),
            chapterId = "347655_2",
            script = chapterLogScript(version, "0x40c*0x6+0x1b37+-0x322d", "0x1*0x31d+-0x18c1+0x1778")
        )

        assertNull(result.warning)
        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text((opening + listOf("正文甲", "正文乙")).joinToString("\n\n")),
                LinovelibChapterContentParser.Part.Image("https://www.linovelib.com/img.jpg"),
                LinovelibChapterContentParser.Part.Text("正文丙\n\n内嵌文字\n\n\n正文丁\n\n正文戊\n\n正文己")
            ),
            result.parts
        )
    }

    @Test
    fun parseContinuesToSeededRestoreWhenExplicitOrderIsIncomplete() {
        val result = parse(
            """
                <div id="TextContent">
                    ${problemParagraphs { index -> if (index == 0) " style=\"order: 1\"" else "" }}
                </div>
            """.trimIndent(),
            chapterId = "225115"
        )

        val texts = result.paragraphs()
        assertNull(result.warning)
        assertEquals("「呃，outcome……吗？拼法是……」", texts[19])
        assertEquals("我小声念出来，然后翻开单字卡。", texts[20])
        assertTrue(texts.indexOf("前往打工书店的途中──") > 20)
    }

    @Test
    fun parseRestoresLinovelibSeededOrderForNestedParagraphs() {
        val result = parse(
            """
                <div id="TextContent">
                    <div class="chapter-inner">
                        ${problemParagraphs()}
                    </div>
                </div>
            """.trimIndent(),
            chapterId = "225115"
        )

        val texts = result.paragraphs()
        assertNull(result.warning)
        assertEquals("「呃，outcome……吗？拼法是……」", texts[19])
        assertEquals("我小声念出来，然后翻开单字卡。", texts[20])
        assertTrue(texts.indexOf("前往打工书店的途中──") > 20)
    }

    @Test
    fun parseDoesNotReturnDomOrderWhenSeededRestoreFails() {
        val result = parse(
            """
                <div id="TextContent">
                    ${problemParagraphs()}
                </div>
            """.trimIndent(),
            chapterId = "bad-id"
        )

        assertNotNull(result.warning)
        assertTrue(result.parts.isEmpty())
    }

    @Test
    fun parseMergesAdjacentTextParagraphsWithBlankLine() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一段</p>
                    <p>第二段</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一段\n\n第二段")), result.parts)
    }

    @Test
    fun parseKeepsSectionBlankLineFromConsecutiveBreaks() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一小节<br><br><br>第二小节</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一小节\n\n\n第二小节")), result.parts)
    }

    @Test
    fun parseKeepsSectionBlankLineFromBlankBlock() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一小节末段</p>
                    <p><br></p>
                    <p>第二小节首段</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一小节末段\n\n\n第二小节首段")), result.parts)
    }

    @Test
    fun parseKeepsSectionBlankLineFromTopLevelBreak() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>对我们来说是高中最后一次的文化祭开始了。</p>
                    <br>
                    <p>教室以布幕区隔前后，后面一半是后场。当然，桌椅堆在更后方。</p>
                </div>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text(
                    "对我们来说是高中最后一次的文化祭开始了。\n\n\n教室以布幕区隔前后，后面一半是后场。当然，桌椅堆在更后方。"
                )
            ),
            result.parts
        )
    }

    @Test
    fun parseKeepsInlineBreakInsideParagraph() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一行<br>第二行</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一行\n第二行")), result.parts)
    }

    @Test
    fun parseKeepsTopLevelBreakDuringSeededRestore() {
        val paragraphs = (0 until 123).joinToString("\n") { index ->
            val text = when (index) {
                32 -> "对我们来说是高中最后一次的文化祭开始了。"
                58 -> "教室以布幕区隔前后，后面一半是后场。当然，桌椅堆在更后方。"
                else -> "段落$index"
            }
            if (index == 37) "<p>$text</p>\n<br>" else "<p>$text</p>"
        }
        val result = parse(
            """
                <div id="TextContent">
                    $paragraphs
                </div>
            """.trimIndent(),
            chapterId = "245421"
        )

        assertNull(result.warning)
        assertTrue(
            (result.parts.single() as LinovelibChapterContentParser.Part.Text).text.contains(
                "对我们来说是高中最后一次的文化祭开始了。\n\n\n教室以布幕区隔前后，后面一半是后场。当然，桌椅堆在更后方。"
            )
        )
    }

    @Test
    fun parseCoalescesConsecutiveBlankBlocksAsSectionBlankLine() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>第一小节末段</p>
                    <p><br></p>
                    <p>&nbsp;</p>
                    <p>第二小节首段</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一小节末段\n\n\n第二小节首段")), result.parts)
    }

    @Test
    fun parseKeepsTrailingSectionBreakForPagedMerge() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>本页末段</p>
                    <p><br></p>
                </div>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text("本页末段"),
                LinovelibChapterContentParser.Part.SectionBreak
            ),
            result.parts
        )
    }

    @Test
    fun parseDoesNotPromoteImageBeforeBreakToSectionSpacing() {
        val result = parse(
            """
                <div id="TextContent">
                    <p>插图前小节</p>
                    <p><br></p>
                    <img src="/img.jpg">
                </div>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Text("插图前小节"),
                LinovelibChapterContentParser.Part.Image("https://www.linovelib.com/img.jpg")
            ),
            result.parts
        )
    }

    @Test
    fun parseDoesNotPromoteImageAfterBreakToSectionSpacing() {
        val result = parse(
            """
                <div id="TextContent">
                    <img src="/img.jpg">
                    <p><br></p>
                    <p>插图后小节</p>
                </div>
            """.trimIndent()
        )

        assertEquals(
            listOf(
                LinovelibChapterContentParser.Part.Image("https://www.linovelib.com/img.jpg"),
                LinovelibChapterContentParser.Part.Text("插图后小节")
            ),
            result.parts
        )
    }

    @Test
    fun parseRestoresExplicitOrderWithBlankSectionBreak() {
        val result = parse(
            """
                <div id="TextContent">
                    <p style="order: 2">第二小节首段</p>
                    <p><br></p>
                    <p style="order: 1">第一小节末段</p>
                </div>
            """.trimIndent()
        )

        assertNull(result.warning)
        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一小节末段\n\n\n第二小节首段")), result.parts)
    }

    @Test
    fun parseKeepsBlankSectionBreakDuringSeededRestore() {
        val paragraphs = (0..21).joinToString("\n") { index ->
            if (index == 0) {
                "<p>段落0</p>\n<p><br></p>"
            } else {
                "<p>段落$index</p>"
            }
        }
        val result = parse(
            """
                <div id="TextContent">
                    $paragraphs
                </div>
            """.trimIndent(),
            chapterId = "225115"
        )

        assertNull(result.warning)
        assertTrue((result.parts.single() as LinovelibChapterContentParser.Part.Text).text.startsWith("段落0\n\n\n段落1\n\n段落2"))
    }

    @Test
    fun parseKeepsBlankLinesBetweenRestoredParagraphs() {
        val result = parse(
            """
                <div id="TextContent">
                    <p style="order: 2">第二段</p>
                    <p style="order: 1">第一段</p>
                    <p style="order: 3">第三段</p>
                </div>
            """.trimIndent()
        )

        assertEquals(listOf(LinovelibChapterContentParser.Part.Text("第一段\n\n第二段\n\n第三段")), result.parts)
    }

    @Test
    fun chapterLogRulesAreReadFromTheScriptInsteadOfTheVersionName() {
        val version = "ab-756679c4999faffc8a3e9c41"
        val script = chapterLogScript(version, "-0x1e7b+-0xf1*-0xb+0x166c", "0x1b*0x129+0x5e*0xd+-0x204b")
        val expected = LinovelibChapterOrderRules(20, 588, 974, 9302, 49397, 233280)
        assertEquals(expected, parseLinovelibChapterOrderRules(script, version))
        assertEquals(expected, parseLinovelibChapterOrderRules(script.replace("Math[d(0x15a)]", "Math['floor']"), version))
        assertNull(parseLinovelibChapterOrderRules(script.replace("Math[d(0x15a)]", "Math['ceil']"), version))
        assertNull(parseLinovelibChapterOrderRules(script, "ab-mismatched"))
        assertNull(parseLinovelibChapterOrderRules(script.replace("i--", "i++"), version))
    }

    private fun chapterLogScript(version: String, seedMultiplier: String, seedOffset: String): String = """
        /* JIEQI_READER_RULES_BEGIN */
        /* chapterlog: $version */
        if(!n)return;var fixed=0x8e5+0x5*0x73c+0x1*-0x2cfd;function shuffle(a,s){var d=decoder;s=Number(s);for(var i=a[d(0x153)]-(-0xe5+-0x1*-0x2589+-0x24a3*0x1);i>-0x1*-0x143b+-0x78d*0x1+-0xcae*0x1;i--){s=(s*(-0x9b*-0x1+-0x11b*-0x25+-0x52c*0x1)+(0xbdea+0x17f7d*-0x1+0x3e*0x63c))%(0x66019+0xc*-0x3ffe+0x2f0f);var j=Math[d(0x15a)](s/(0x4f01f+-0xa0f*0x87+-0xb*-0x5b5e)*(i+(0x2385+0x4*0x445+-0x3498))),t=a[i];a[i]=a[j],a[j]=t;}return a;}var seed=Number(id)*($seedMultiplier)+($seedOffset),order=[];if(n>fixed){var front=[],tail=[];for(var j=0;j<n;j++)(j<fixed?front:tail).push(j);shuffle(tail,seed),order=front.concat(tail);}
        /* JIEQI_READER_RULES_END */
    """.trimIndent()

    private fun parse(
        html: String,
        chapterId: String? = null,
        script: String? = null
    ): LinovelibChapterContentParser.ParseResult {
        val document = Jsoup.parse(html, "https://www.linovelib.com/novel/1/1.html")
        val content = document.selectFirst("#TextContent") ?: error("missing content")
        val rules = script?.let {
            requireNotNull(parseLinovelibChapterOrderRules(it, requireNotNull(content.linovelibChapterLogVersion())))
        }
        return LinovelibChapterContentParser.parse(content, chapterId, rules) { image ->
            image.absUrl("src").ifBlank { image.attr("src") }.let { src ->
                when {
                    src.startsWith("//") -> "https:$src"
                    src.startsWith("/") -> "https://www.linovelib.com$src"
                    else -> src
                }
            }
        }
    }

    private fun problemParagraphs(attrs: (Int) -> String = { "" }): String = (0 until 123).joinToString("\n") { index ->
        val text = when (index) {
            19 -> "「呃，outcome……吗？拼法是……」"
            20 -> "前往打工书店的途中──"
            103 -> "我小声念出来，然后翻开单字卡。"
            else -> "段落$index"
        }
        "<p${attrs(index)}>$text</p>"
    }

    private fun LinovelibChapterContentParser.ParseResult.paragraphs(): List<String> = parts
        .filterIsInstance<LinovelibChapterContentParser.Part.Text>()
        .flatMap { it.text.split("\n\n") }
}
