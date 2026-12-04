package indi.dmzz_yyhyy.lightnovelreader.data.web

import io.nightfish.lightnovelreader.api.book.BookInformation
import io.nightfish.lightnovelreader.api.identifier.Identifier

/** 早期 API 4 的 List<String> 和新版标签列表具有相同的 JVM 签名。 */
internal fun BookInformation.withTypedTags(): BookInformation {
    val rawTags: List<*> = tags
    if (rawTags.all { it is Identifier.Tag }) return this
    return copy(tags = rawTags.mapNotNull { tag ->
        when (tag) {
            is Identifier.Tag -> tag
            is String -> tag.takeIf(String::isNotBlank)?.let { Identifier.Tag(id.namespace, it) }
            else -> null
        }
    })
}
