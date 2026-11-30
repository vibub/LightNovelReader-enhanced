package indi.dmzz_yyhyy.lightnovelreader.utils

import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import io.nightfish.lightnovelreader.api.identifier.Identifier

private const val LEGACY_WENKU8_SOURCE_ID = -791439186
private val wenku8SourceId = "Wenku8".ofId(Identifier::DataSource)

/** 将旧版数字或不带类型的书源标识符转换成类型化书源标识符。 */
fun String.convertOldId(): Identifier.DataSource {
    if (startsWith("datasource:")) return Identifier.parseAs<Identifier.DataSource>(this)
    if (this == LEGACY_WENKU8_SOURCE_ID.toString()) return wenku8SourceId
    if (this == LinovelibConstants.LEGACY_SOURCE_ID.toString()) return LinovelibConstants.SOURCE_ID
    val parts = split(':', limit = 2)
    return if (parts.size == 2) Identifier.DataSource(parts[0], parts[1])
    else ofId(Identifier::DataSource)
}

/** 使用旧版的数字规则匹配历史下载任务及缓存；新版标识符的哈希包含类型。 */
internal fun Identifier.DataSource.toLegacyCompatibleSourceId(): Int = when (this) {
    LinovelibConstants.SOURCE_ID -> LinovelibConstants.LEGACY_SOURCE_ID
    wenku8SourceId -> LEGACY_WENKU8_SOURCE_ID
    else -> 31 * namespace.hashCode() + id.hashCode()
}

internal fun <T : Identifier> String.ofId(factory: (String, String) -> T): T =
    factory(Identifier.HOST_NAMESPACE, this)
