package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.account

import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import io.nightfish.lightnovelreader.api.userdata.UserDataPath
import io.nightfish.lightnovelreader.api.userdata.UserDataRepositoryApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.builtins.serializer
import java.time.Instant

class LinovelibAccountStore(
    private val userDataRepository: UserDataRepositoryApi
) {
    // 保留原路径和宿主命名空间，以便继续读取迁移后的登录数据。
    private val cookieData = userDataRepository.userData(UserDataPath(LinovelibConstants.COOKIE_PATH, String.serializer()))
    private val lastSyncTimeData = userDataRepository.userData(UserDataPath(LinovelibConstants.LAST_SYNC_TIME_PATH, String.serializer()))
    private val lastSyncErrorData = userDataRepository.userData(UserDataPath(LinovelibConstants.LAST_SYNC_ERROR_PATH, String.serializer()))
    private val lastSyncSummaryData = userDataRepository.userData(UserDataPath(LinovelibConstants.LAST_SYNC_SUMMARY_PATH, String.serializer()))

    @Volatile
    private var cachedCookie: String = ""

    fun getCookie(): String = cachedCookie

    suspend fun refreshCookie(): String = cookieData.getOrDefault("").trim().also {
        cachedCookie = it
    }

    fun getCookieFlow(): Flow<String> = cookieData.getFlowWithDefault("").onEach {
        cachedCookie = it.trim()
    }

    fun hasCookie(): Boolean = cachedCookie.isNotBlank()

    suspend fun hasStoredCookie(): Boolean = refreshCookie().isNotBlank()

    fun hasCookieFlow(): Flow<Boolean> = getCookieFlow().map { it.isNotBlank() }

    suspend fun saveCookie(cookie: String) {
        cachedCookie = cookie.trim()
        cookieData.set(cachedCookie)
        lastSyncTimeData.set(Instant.now().toString())
        lastSyncSummaryData.set("Cookie 已保存")
        lastSyncErrorData.set("")
    }

    suspend fun clearCookie() {
        cachedCookie = ""
        userDataRepository.remove(cookieData.definition)
        userDataRepository.remove(lastSyncTimeData.definition)
        userDataRepository.remove(lastSyncErrorData.definition)
        userDataRepository.remove(lastSyncSummaryData.definition)
    }

    fun getLastSyncTimeFlow(): Flow<String> = lastSyncTimeData.getFlowWithDefault("")

    fun getLastSyncErrorFlow(): Flow<String> = lastSyncErrorData.getFlowWithDefault("")

    fun getLastSyncSummaryFlow(): Flow<String> = lastSyncSummaryData.getFlowWithDefault("")

    suspend fun markSyncSuccess(time: String, summary: String) {
        lastSyncTimeData.set(time)
        lastSyncSummaryData.set(summary)
        lastSyncErrorData.set("")
    }

    suspend fun markSyncError(message: String) {
        lastSyncErrorData.set(message)
    }
}
