package indi.dmzz_yyhyy.lightnovelreader.data.update

import android.util.Log
import androidx.compose.ui.util.fastFilter
import indi.dmzz_yyhyy.lightnovelreader.utils.md.HtmlToMdUtil
import kotlinx.coroutines.flow.MutableStateFlow
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/***
 * Github的更新源获取
 * 我们知道github api
 * 但是为了可以让github加速生效(大多数加速方案不支持github api), 我们被迫选择解析网页
 */
object GithubParser {
    private const val REPOSITORY_SLUG = "vibub/LightNovelReader-enhanced"
    private const val REPOSITORY_PATH = "/vibub/LightNovelReader-enhanced"
    private const val LATEST_RELEASE_PATH = "$REPOSITORY_PATH/releases/latest"
    private const val BUILD_GRADLE_PATH = "app/build.gradle.kts"
    private const val DEFAULT_BRANCH = "refactoring"
    private const val WORKFLOW_FILE = "marge.yml"
    private const val NIGHTLY_HOST = "https://nightly.link"
    private const val CI_ARTIFACT_TIMEOUT_MILLIS = 4_000
    private const val CI_NOTES_PAGE_TIMEOUT_MILLIS = 2_500
    private const val CI_RUN_LOOKBACK = 4
    private val versionCodeRegex = Regex("versionCode = ([0-9_]+)")
    private val versionNameRegex = Regex("versionName = (.*)")
    private val artifactNameRegex = Regex("""LightNovelReader-([^/\s]+)-([0-9]+)-release\.zip""")
    private val ciCommitPathRegex = Regex("""(?:https://github\.com)?($REPOSITORY_PATH/commit/[0-9a-fA-F]{40})(?:[?#].*)?""")
    private val regex = Regex("([0-9]*\\.[0-9]*\\.[0-9]*\\.[0-9]*).*[^.]github.com\\n")
    private const val RAW_HOST = "https://github.com"
    private const val PROXY_HOST = "https://dgithub.xyz"
    private var host = RAW_HOST

    internal fun rawGithubUrlCandidatesForTest(ref: String, path: String): List<String> =
        rawGithubUrlCandidates(ref, path)

    internal fun githubAssetUrlCandidatesForTest(href: String): List<String> =
        githubAssetUrlCandidates(href)

    internal fun latestReleasePathForTest(): String = LATEST_RELEASE_PATH

    private fun rawGithubUrlCandidates(ref: String, path: String): List<String> {
        val normalizedPath = path.trimStart('/')
        return listOf(
            "https://raw.githubusercontent.com/$REPOSITORY_SLUG/$ref/$normalizedPath",
            "https://gh-proxy.com/raw.githubusercontent.com/$REPOSITORY_SLUG/$ref/$normalizedPath"
        )
    }

    private fun githubAssetUrlCandidates(href: String): List<String> {
        val normalizedHref = when {
            href.startsWith("https://github.com") -> href.removePrefix("https://github.com")
            href.startsWith("/") -> href
            else -> "/$href"
        }
        return listOf(
            "https://github.com$normalizedHref",
            "https://gh-proxy.com/github.com$normalizedHref"
        )
    }

    private fun fetchTextFromCandidates(urls: List<String>): String {
        var lastError: Exception? = null
        urls.forEach { url ->
            try {
                return Jsoup
                    .connect(url)
                    .ignoreContentType(true)
                    .get()
                    .outputSettings(
                        Document.OutputSettings()
                            .prettyPrint(false)
                            .syntax(Document.OutputSettings.Syntax.xml)
                    )
                    .toString()
            } catch (e: Exception) {
                lastError = e
                Log.w("GithubParser", "failed to fetch $url: ${e.message}")
            }
        }
        throw lastError ?: IOException("No URL candidates provided")
    }

    private fun fetchRawGithubText(ref: String): String =
        fetchTextFromCandidates(rawGithubUrlCandidates(ref, BUILD_GRADLE_PATH))

    private fun updateHost(): String {
        try {
            Jsoup.connect(host).timeout(1500).get()
            return host
        } catch (_: Exception) {
        }
        try {
            Jsoup.connect(RAW_HOST).timeout(1500).get()
            return RAW_HOST
        } catch (_: Exception) {
        }
        try {
            Jsoup.connect(PROXY_HOST).timeout(1500).get()
            return PROXY_HOST
        } catch (_: Exception) {
        }
        try {
            fetchTextFromCandidates(
                listOf(
                    "https://raw.githubusercontent.com/frankwuzp/github-host/main/hosts",
                    "https://gh-proxy.com/raw.githubusercontent.com/frankwuzp/github-host/main/hosts"
                )
            )
                .let(regex::find)
                ?.groups
                ?.get(1)
                ?.value
                ?.let { return "http://$it" }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return RAW_HOST
    }

    data class GithubRelease(
        override val version: Int,
        override val versionName: String,
        override val releaseNotes: String,
        override val downloadUrl: String,
        override val downloadUrls: List<String> = listOf(downloadUrl),
        override val downloadFileProgress: ((File, File) -> Unit)? = null,
        internal val loadDetailedReleaseNotes: (() -> String?)? = null
    ) : Release

    private fun connectGithubPage(url: String) =
        Jsoup.connect(url).also {
            if (url.startsWith("http://")) it.header("Host", "github.com")
        }

    internal data class CIRun(val path: String, val title: String)

    internal fun workflowRuns(workflowDocument: Document): Sequence<CIRun> =
        workflowDocument.select(
            """a[href~=^(https://github\.com)?$REPOSITORY_PATH/actions/runs/[0-9]+$]"""
        ).asSequence().map { link ->
            CIRun(link.attr("href").removePrefix(RAW_HOST), link.text())
        }.distinctBy(CIRun::path)

    internal fun findCIArtifact(
        workflowDocument: Document,
        loadArtifacts: (CIRun) -> Document?
    ): Pair<CIRun, CIArtifact>? = workflowRuns(workflowDocument)
        .take(CI_RUN_LOOKBACK)
        .firstNotNullOfOrNull { run ->
            loadArtifacts(run)?.let { workflowRunArtifact(it, run.path) }?.let { run to it }
        }

    internal data class CIArtifact(val version: Int, val versionName: String, val downloadUrl: String)

    internal fun workflowRunArtifact(document: Document, actionRunHref: String): CIArtifact? {
        val runUrlPrefix = "$NIGHTLY_HOST$actionRunHref/"
        return document.select("table td a[href]").firstNotNullOfOrNull { link ->
            val downloadUrl = link.absUrl("href")
            if (!downloadUrl.startsWith(runUrlPrefix)) return@firstNotNullOfOrNull null
            val fileName = downloadUrl.removePrefix(runUrlPrefix).substringBefore('?').substringBefore('#')
            val match = artifactNameRegex.matchEntire(fileName) ?: return@firstNotNullOfOrNull null
            val version = match.groupValues[2].toIntOrNull() ?: return@firstNotNullOfOrNull null
            CIArtifact(version, match.groupValues[1], downloadUrl)
        }
    }

    internal fun ciCommitBody(run: CIRun, loadPage: (String) -> Document): String? {
        val commitPath = loadPage(run.path).select("""a[href*="$REPOSITORY_PATH/commit/"]""")
            .firstNotNullOfOrNull { ciCommitPathRegex.matchEntire(it.attr("href"))?.groupValues?.get(1) }
            ?: return null
        val commitDocument = loadPage(commitPath)
        val description = commitDocument.selectFirst(".extended-commit-description-container pre, pre.commit-desc")
            ?: commitDocument.selectFirst(".extended-commit-description-container")
        return description?.wholeText()?.trimIndent()?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun progressReleasePage(url: String, updatePhase: MutableStateFlow<String>): Release? {
        Jsoup
            .connect(url)
            .also {
                if (url.startsWith("http://")) it.header("Host", "github.com")
            }
            .get()
            .let { releaseDocument ->
                updatePhase.tryEmit("GitHub步骤: 获取apk下载链接")
                val downloadHref = releaseDocument
                    .select("include-fragment")
                    .fastFilter { it.attr("src").contains("releases") }
                    .first()
                    .attr("src")
                    .replace("https://github.com", host)
                    .let(Jsoup::connect)
                    .also {
                        if (host.startsWith("http://")) it.header("Host", "github.com")
                    }
                    .get()
                    .select("""a[href^="$REPOSITORY_PATH/releases/download/"]""")
                    .map { it.attr("href") }
                    .firstOrNull { it.endsWith("apk") }
                    ?: Log.e("GithubParser", "failed to get downloadUrl").let { return null }
                val downloadUrls = githubAssetUrlCandidates(downloadHref)
                val downloadUrl = downloadUrls.first()
                updatePhase.tryEmit("GitHub步骤: 拉取远程分支版本号")
                val tag = releaseDocument
                    .select("""a[href^="$REPOSITORY_PATH/tree/"]""")
                    .attr("href")
                    .replace("$REPOSITORY_PATH/tree/", "")
                val gradle = fetchRawGithubText("refs/tags/$tag")
                val versionCode = versionCodeRegex.find(gradle)?.groups?.get(1)?.value?.replace("_", "")?.toIntOrNull() ?: Log.e("GithubParser", "failed to get versionCode").also { return null }
                val versionName = versionNameRegex.find(gradle)?.groups?.get(1)?.value?.replace("\"", "") ?: Log.e("GithubParser", "failed to get versionName").also { return null }
                updatePhase.tryEmit("GitHub步骤: 解析更新日志")
                val releaseNotes = releaseDocument
                    .selectFirst("div.markdown-body")
                    .toString()
                    .let(HtmlToMdUtil::convertHtml)
                return GithubRelease(
                    versionCode,
                    versionName.toString(),
                    releaseNotes,
                    downloadUrl,
                    downloadUrls
                )
            }
    }

    object ReleaseParser: UpdateParser {
        override fun parser(updatePhase: MutableStateFlow<String>): Release? {
            System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
            host = updateHost()
            updatePhase.tryEmit("GitHub步骤: 获取最新Release")
            return progressReleasePage(host + LATEST_RELEASE_PATH, updatePhase)
        }
    }
    object DevelopmentParser: UpdateParser {
        private const val URL = "$REPOSITORY_PATH/releases"
        override fun parser(updatePhase: MutableStateFlow<String>): Release? {
            System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
            host = updateHost()
            val releasePath = Jsoup
                .connect(host+ URL)
                .also {
                    if (host.startsWith("http://")) it.header("Host", "github.com")
                }
                .get()
                .selectFirst("""a[href^="$REPOSITORY_PATH/releases/tag/"]""")
                ?.attr("href")
                ?: return null
            updatePhase.tryEmit("GitHub步骤: 获取最新Release")
            return progressReleasePage(host + releasePath, updatePhase)
        }
    }
    object CIParser: UpdateParser {
        private const val URL = "$REPOSITORY_PATH/actions/workflows/$WORKFLOW_FILE?query=branch%3A$DEFAULT_BRANCH+is%3Asuccess"
        override fun parser(updatePhase: MutableStateFlow<String>): Release? {
            System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
            val githubHost = updateHost()
            updatePhase.tryEmit("GitHub步骤: 获取最新成功的 CI 构建")
            val document = connectGithubPage(githubHost + URL).timeout(6_000).get()
            updatePhase.tryEmit("GitHub步骤: 获取apk下载链接")
            val (run, artifact) = findCIArtifact(document) { run ->
                try {
                    Jsoup.connect("$NIGHTLY_HOST${run.path}").timeout(CI_ARTIFACT_TIMEOUT_MILLIS).get()
                } catch (e: IOException) {
                    if (Thread.currentThread().isInterrupted) throw e
                    Log.w("GithubParser", "Failed to load CI artifacts for ${run.path}", e)
                    null
                }
            } ?: return null
            val downloadFileProgress: ((File, File) -> Unit) = { zipFile, targetApk ->
                try {

                    ZipFile(zipFile).use { zip ->
                        val apkEntry = zip.entries().asSequence()
                            .filterNot { it.isDirectory }
                            .find { entry ->
                                entry.name.endsWith(".apk") &&
                                        "release" in entry.name
                            }

                            ?: throw IOException("failed to extract apk file from archive [${zipFile.name}]")

                        targetApk.parentFile?.mkdirs()
                        if (targetApk.exists()) targetApk.delete()

                        zip.getInputStream(apkEntry).use { input ->
                            targetApk.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e("Unzip", "failed to extract: ${e.message}")
                    targetApk.delete()
                    throw e
                }
            }
            fun releaseNotes(body: String? = null): String = buildString {
                appendLine("**注意! 这是一个由 GitHub Actions 构建出来的版本, 此版本未经过严格测试**")
                if (run.title.isNotBlank()) {
                    appendLine()
                    appendLine(run.title)
                }
                if (body != null) {
                    appendLine()
                    appendLine(body)
                }
                appendLine()
                append("[GitHub Actions]($RAW_HOST${run.path})")
            }

            // 先返回可下载的构建，之后再补载同一次运行的提交正文。
            return GithubRelease(
                version = artifact.version,
                versionName = artifact.versionName,
                releaseNotes = releaseNotes(),
                downloadUrl = artifact.downloadUrl,
                downloadFileProgress = downloadFileProgress,
                loadDetailedReleaseNotes = {
                    ciCommitBody(run) { path ->
                        connectGithubPage(githubHost + path).timeout(CI_NOTES_PAGE_TIMEOUT_MILLIS).get()
                    }?.let(::releaseNotes)
                }
            )
        }
    }
}