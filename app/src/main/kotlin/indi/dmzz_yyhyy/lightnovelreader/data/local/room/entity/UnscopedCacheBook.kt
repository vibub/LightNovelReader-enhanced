package indi.dmzz_yyhyy.lightnovelreader.data.local.room.entity

import io.nightfish.lightnovelreader.api.identifier.Identifier

/** 仅用于没有书本归属的旧缓存或仅提供章节标识符的插件调用。 */
internal fun unscopedCacheBook(namespace: String) = Identifier.Book(namespace, ":legacy-unscoped:")
