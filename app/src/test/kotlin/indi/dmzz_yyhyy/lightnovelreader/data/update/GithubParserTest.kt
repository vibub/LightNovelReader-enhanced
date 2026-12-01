package indi.dmzz_yyhyy.lightnovelreader.data.update

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GithubParserTest {
    @Test
    fun missingArtifactFallsBackToEarlierRunWithMatchingTitleAndCommitBody() {
        val latest = "/vibub/LightNovelReader-enhanced/actions/runs/36703513649"
        val previous = "/vibub/LightNovelReader-enhanced/actions/runs/35198532565"
        val workflow = Jsoup.parse(
            """
            <a href="$latest/workflow">工作流文件</a>
            <h3><a href="https://github.com$latest">最新构建</a></h3>
            <a href="$latest">同一次构建</a>
            <h3><a href="$previous">仍有产物的构建</a></h3>
            """.trimIndent()
        )
        val visited = mutableListOf<String>()
        val result = GithubParser.findCIArtifact(workflow) { run ->
            visited.add(run.path)
            if (run.path == latest) return@findCIArtifact null
            Jsoup.parse(
                """<table><tr><td><a href="${run.path}/LightNovelReader-1.3.3-10303018-release.zip">下载</a></td></tr></table>""",
                "https://nightly.link${run.path}"
            )
        }
        assertEquals(listOf(latest, previous), visited)
        val (selectedRun, artifact) = checkNotNull(result)
        assertEquals(GithubParser.CIRun(previous, "仍有产物的构建"), selectedRun)
        assertEquals(10303018, artifact.version)

        val commitPath = "/vibub/LightNovelReader-enhanced/commit/ded081de679499ee005322463272c929444da03a"
        val runPage = Jsoup.parse(
            """<a href="https://github.com$commitPath?example=1">构建提交</a>"""
        )
        val commitPage = Jsoup.parse(
            """
            <div class="extended-commit-description-container">
                <pre>
                  - 更新筛选选项
                    - 刷新过期缓存
                  - 修复结果回填
                </pre>
            </div>
            """.trimIndent()
        )
        val pages = mapOf(previous to runPage, commitPath to commitPage)
        assertEquals(
            "- 更新筛选选项\n  - 刷新过期缓存\n- 修复结果回填",
            GithubParser.ciCommitBody(selectedRun, pages::getValue)
        )
        assertNull(GithubParser.ciCommitBody(selectedRun) { Jsoup.parse("") })
    }

    @Test
    fun workflowRunArtifactSelectsVersionedReleaseArchiveFromTheSameRun() {
        val run = "/vibub/LightNovelReader-enhanced/actions/runs/36703513649"
        val document = Jsoup.parse(
            """
            <table>
                <tr><td><a href="$run/mapping.zip">mapping</a></td></tr>
                <tr><td><a href="$run/LightNovelReader-1.3.3-10303018-debug.zip">debug</a></td></tr>
                <tr><td><a href="${run}0/LightNovelReader-1.3.4-10304000-release.zip">other run</a></td></tr>
                <tr><td><a href="$run/LightNovelReader-1.3.3-10303018-release.zip">download</a></td></tr>
            </table>
            """.trimIndent(),
            "https://nightly.link$run"
        )
        assertEquals(
            GithubParser.CIArtifact(
                10303018,
                "1.3.3",
                "https://nightly.link$run/LightNovelReader-1.3.3-10303018-release.zip"
            ),
            GithubParser.workflowRunArtifact(document, run)
        )
        assertNull(GithubParser.workflowRunArtifact(document, "${run}1"))
    }

    @Test
    fun latestReleasePathUsesStableGithubEndpoint() {
        assertEquals(
            "/vibub/LightNovelReader-enhanced/releases/latest",
            GithubParser.latestReleasePathForTest()
        )
    }

    @Test
    fun rawGithubUrlCandidatesPreferDirectUrlBeforeProxy() {
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/vibub/LightNovelReader-enhanced/refs/heads/refactoring/app/build.gradle.kts",
                "https://gh-proxy.com/raw.githubusercontent.com/vibub/LightNovelReader-enhanced/refs/heads/refactoring/app/build.gradle.kts"
            ),
            GithubParser.rawGithubUrlCandidatesForTest(
                ref = "refs/heads/refactoring",
                path = "app/build.gradle.kts"
            )
        )
    }

    @Test
    fun githubAssetUrlCandidatesPreferDirectUrlBeforeProxy() {
        assertEquals(
            listOf(
                "https://github.com/vibub/LightNovelReader-enhanced/releases/download/v1.0/app-release.apk",
                "https://gh-proxy.com/github.com/vibub/LightNovelReader-enhanced/releases/download/v1.0/app-release.apk"
            ),
            GithubParser.githubAssetUrlCandidatesForTest(
                "/vibub/LightNovelReader-enhanced/releases/download/v1.0/app-release.apk"
            )
        )
    }
}
