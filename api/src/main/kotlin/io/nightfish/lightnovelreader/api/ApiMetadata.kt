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
     * 与上游保持 API 4。宿主还需根据现代接口或旧接口的实际二进制契约判断兼容性。
     *
     * @since Api 2
     */
    const val API_VERSION: Int = 4
}