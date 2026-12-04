package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.book

import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import org.jsoup.nodes.Element

internal const val LINOVELIB_CHAPTER_LOG_PATH = "/scripts/chapterlog.js"

internal data class LinovelibChapterOrderRules(
    val fixedCount: Int,
    val seedMultiplier: Long,
    val seedOffset: Long,
    val shuffleMultiplier: Long,
    val shuffleIncrement: Long,
    val shuffleModulus: Long
) {
    companion object {
        val Legacy = LinovelibChapterOrderRules(20, 126, 232, 9302, 49397, 233280)
    }
}

internal fun Element.linovelibChapterLogVersion(): String? {
    if (id() != "TextContent") return null
    return ownerDocument()?.select("script[src]")?.firstNotNullOfOrNull { script ->
        val src = script.attr("src").substringBefore('#')
        val path = src.substringBefore('?').removePrefix(LinovelibConstants.BASE_URL)
        if (path != LINOVELIB_CHAPTER_LOG_PATH) return@firstNotNullOfOrNull null
        src.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("v=ab-") }
            ?.removePrefix("v=")
    }
}

/** 只读取已知洗牌结构中的整数常量，不执行或解释站点脚本。 */
internal fun parseLinovelibChapterOrderRules(source: String, version: String): LinovelibChapterOrderRules? {
    if (source.length > 128_000) return null
    val section = source.substringAfter("/* JIEQI_READER_RULES_BEGIN */", "")
    val versionMarker = "/* chapterlog: $version */"
    if (!section.trimStart().startsWith(versionMarker) || "/* JIEQI_READER_RULES_END */" !in section) return null
    val body = section.substringBefore("/* JIEQI_READER_RULES_END */")
    val shuffle = SHUFFLE_RULE.find(body) ?: return null
    val seed = SEED_RULE.find(body, shuffle.range.last + 1) ?: return null
    val (_, fixedName, fixedCountExpression, shuffleName) = shuffle.groupValues
    val (seedMultiplierExpression, seedOffsetExpression, fixedReference, shuffleReference) = seed.groupValues.drop(2)
    if (fixedReference != fixedName || shuffleReference != shuffleName) return null

    val fixedCount = parseIntegerExpression(fixedCountExpression)?.takeIf { it in 0..200 } ?: return null
    val seedMultiplier = parseIntegerExpression(seedMultiplierExpression)?.takeIf { it in 1..100_000 } ?: return null
    val seedOffset = parseIntegerExpression(seedOffsetExpression)?.takeIf { it in 0..100_000 } ?: return null
    val shuffleModulus = shuffle.integer(11)?.takeIf { it in 2..10_000_000 } ?: return null
    val shuffleMultiplier = shuffle.integer(9)?.takeIf { it in 1 until shuffleModulus } ?: return null
    val shuffleIncrement = shuffle.integer(10)?.takeIf { it in 0 until shuffleModulus } ?: return null
    if (shuffle.integer(7) != 1L || shuffle.integer(8) != 0L ||
        shuffle.integer(12) != shuffleModulus || shuffle.integer(13) != 1L
    ) return null
    return LinovelibChapterOrderRules(
        fixedCount.toInt(), seedMultiplier, seedOffset, shuffleMultiplier, shuffleIncrement, shuffleModulus
    )
}

private fun parseIntegerExpression(expression: String): Long? {
    val terms = INTEGER_TERM.findAll(expression).toList()
    if (terms.isEmpty() || terms.joinToString("") { it.value } != expression) return null
    return terms.sumOf { term ->
        term.groupValues[2].split('*').fold(if (term.groupValues[1] == "-") -1L else 1L) { product, factor ->
            val negate = factor.startsWith('-')
            val magnitude = factor.trimStart('+', '-')
            val value = if (magnitude.startsWith("0x")) {
                magnitude.removePrefix("0x").toLong(16)
            } else {
                magnitude.toLong()
            }
            product * if (negate) -value else value
        }
    }
}

internal val LINOVELIB_CHAPTER_LOG_VERSION = Regex("ab-[a-zA-Z0-9_-]{1,80}")
private const val ID = "[a-zA-Z_$][a-zA-Z0-9_$]*"
private const val NUMBER = "(?:0x[0-9a-fA-F]{1,5}|[0-9]{1,6})"
private const val PRODUCT = "[+-]?$NUMBER(?:\\*[+-]?$NUMBER){0,2}"
private const val EXPRESSION = "$PRODUCT(?:[+-]$PRODUCT){0,3}"
private const val MEMBER = "\\[(?:$ID\\($NUMBER\\)|'length')\\]"
private val INTEGER_TERM = Regex("([+-]?)($PRODUCT)")
private fun MatchResult.integer(group: Int): Long? = parseIntegerExpression(groupValues[group])

// 混淆后的变量名每次发布都可能不同，用反向引用核对同一个变量的用途。
private val SHUFFLE_RULE = Regex(
    """return;var ($ID)=($EXPRESSION);function ($ID)\(($ID),($ID)\)\{[^{};]*;\5=Number\(\5\);""" +
        """for\(var ($ID)=\4$MEMBER-\(($EXPRESSION)\);\6>($EXPRESSION);\6--\)\{""" +
        """\5=\(\5\*\(($EXPRESSION)\)\+\(($EXPRESSION)\)\)%\(($EXPRESSION)\);""" +
        """var $ID=Math\[(?:'floor'|$ID\($NUMBER\))\]\(\5/\(($EXPRESSION)\)\*\(\6\+\(($EXPRESSION)\)\)\),"""
)
private val SEED_RULE = Regex(
    """var ($ID)=Number\($ID\)\*\(($EXPRESSION)\)\+\(($EXPRESSION)\),$ID=\[\];""" +
        """if\($ID>($ID)\)\{[^{}]{1,800}?($ID)\($ID,\1\),"""
)
