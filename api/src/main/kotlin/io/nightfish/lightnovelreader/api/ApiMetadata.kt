package io.nightfish.lightnovelreader.api

/**
 * API元数据常量类
 *
 * @since Api 2
 */
object ApiMetadata {
    /**
     * 宿主当前支持的API版本
     *
     * ABI 不兼容时递增。API 5 使用类型化标识符、新的内容渲染契约与 Navigation 3，
     * 不与先前发布的 API 4 二进制兼容。
     *
     * @since Api 2
     */
    const val API_VERSION: Int = 5
}