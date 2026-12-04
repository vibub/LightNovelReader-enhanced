package indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity

import io.nightfish.lightnovelreader.api.identifier.Identifier

/** 仅用于没有书本归属的旧缓存或仅提供章节标识符的插件调用。 */
internal fun unscopedCacheBook(namespace: String) = Identifier.Book(namespace, ":legacy-unscoped:")

private const val AMBIGUOUS_CACHE_BOOK_ID = ":legacy-ambiguous:"
internal const val AMBIGUOUS_CACHE_BOOK_PATTERN = "book:*:$AMBIGUOUS_CACHE_BOOK_ID"

/** 保留已知存在多个候选归属的旧缓存，不允许阅读器自动使用或认领。 */
internal fun ambiguousCacheBook(namespace: String) = Identifier.Book(namespace, AMBIGUOUS_CACHE_BOOK_ID)
