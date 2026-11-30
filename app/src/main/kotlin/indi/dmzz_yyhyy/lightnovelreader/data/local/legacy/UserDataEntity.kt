package indi.dmzz_yyhyy.lightnovelreader.data.local.legacy

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
data class UserDataEntity(

    val path: String,
    val group: String,
    val type: String,
    val value: String
) {
    companion object {
        /** DB 升级与旧备份导入共用；只转换内置路径，不改写数据源键或锚点中的书籍/章节 ID。 */
        internal fun migrateLegacyPaths(
            entities: List<UserDataEntity>,
            preserveLegacyDefaults: Boolean = false
        ): List<UserDataEntity> {
            val readerKeys = setOf(
                "fontSize", "fontWeigh", "keepScreenOn", "enableHideStatusBar",
                "enableBackgroundImage", "backgroundImageDisplayMode", "isUsingFlipPage",
                "isUsingClickFlipPage", "isUsingContinuousScrolling", "isUsingVolumeKeyFlip",
                "volumeKeyContinuousFlipInterval", "flipAnime", "fastChapterChange",
                "batteryIndicatorDisplayMode", "enableTimeIndicator", "enableChapterTitleIndicator",
                "enableReadingChapterProgressIndicator", "enableSimplifiedTraditionalTransform",
                "autoPadding", "topPadding", "bottomPadding", "leftPadding", "rightPadding",
                "textColor", "textDarkColor", "backgroundColor", "backgroundDarkColor",
                "backgroundImageUri", "backgroundDarkImageUri", "backBlockMode"
            )
            fun migratedPath(path: String): String {
                val anchorPrefix = "reader.scrollRestoreAnchor"
                if (path == anchorPrefix || path.startsWith("$anchorPrefix.")) {
                    return "reader.scroll_restore_anchor" + path.removePrefix(anchorPrefix)
                }
                return when (path) {
                    "reader.fontLineHeight", "reader.font_line_height" -> "reader.line_height_new"
                    "reader.fontFamilyUri", "reader.font_family_uri" -> "reader.font_uri"
                    "completedDownloadBookList" -> "completed_download_book_list"
                    "plugin.enabledPlugins" -> "plugin.enabled_plugins"
                    "localBook" -> "local_book"
                    "localBookIds" -> "local_book_ids"
                    else -> {
                        val key = path.removePrefix("reader.")
                        if (path.startsWith("reader.") && key in readerKeys) {
                            "reader." + key.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2")
                                .lowercase(Locale.ROOT)
                        } else path
                    }
                }
            }

            val byPath = entities.associateBy { it.path }
            val fontSize = (byPath["reader.font_size"] ?: byPath["reader.fontSize"])
                ?.value?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: 15f
            val migrated = linkedMapOf<String, UserDataEntity>()
            // 已存在的新路径优先，避免迁移旧键时覆盖更新后的设置。
            entities.sortedBy { if (migratedPath(it.path) == it.path) 1 else 0 }.forEach { entity ->
                val newPath = migratedPath(entity.path)
                val value = if (entity.path == "reader.fontLineHeight" || entity.path == "reader.font_line_height") {
                    val extraSpacing = entity.value.toFloatOrNull()?.takeIf { it.isFinite() } ?: 7f
                    ((fontSize + extraSpacing) / fontSize).toString()
                } else entity.value
                migrated[newPath] = if (newPath == entity.path) entity else entity.copy(
                    path = newPath,
                    group = newPath.substringBeforeLast('.', ""),
                    value = value
                )
            }
            val hasLegacyReaderSettings = entities.any {
                it.path.startsWith("reader.") && !it.path.startsWith("reader.scrollRestoreAnchor") &&
                    migratedPath(it.path) != it.path
            }
            val restoreDefaults = preserveLegacyDefaults || hasLegacyReaderSettings
            if (restoreDefaults && "reader.font_size" !in migrated) {
                migrated["reader.font_size"] = UserDataEntity(
                    path = "reader.font_size",
                    group = "reader",
                    type = "Float",
                    value = fontSize.toString()
                )
            }
            if (restoreDefaults && "reader.font_weigh" !in migrated) {
                migrated["reader.font_weigh"] = UserDataEntity(
                    path = "reader.font_weigh",
                    group = "reader",
                    type = "Float",
                    value = "500.0"
                )
            }
            if (restoreDefaults && "reader.line_height_new" !in migrated) {
                migrated["reader.line_height_new"] = UserDataEntity(
                    path = "reader.line_height_new",
                    group = "reader",
                    type = "Float",
                    value = ((fontSize + 7f) / fontSize).toString()
                )
            }
            return migrated.values.toList()
        }
    }
}
