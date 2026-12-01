package indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import indi.dmzz_yyhyy.lightnovelreader.R
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.LinovelibConstants
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.LinovelibJsoup
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.net.LinovelibRateLimiter
import indi.dmzz_yyhyy.lightnovelreader.defaultplugin.linovelib.search.LinovelibWebSearchRequest
import indi.dmzz_yyhyy.lightnovelreader.utils.network.UserAgentGenerator
import io.nightfish.lightnovelreader.api.error.WebRequestError
import io.nightfish.lightnovelreader.api.identifier.Identifier
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

/** 只为当前用户操作挂载网页；搜索结果交回分页列表，不在后台保留加载器。 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LinovelibSearchLoader(
    request: LinovelibWebSearchRequest,
    onVerificationBrowserOpened: () -> Unit,
    onPageReady: suspend (requestId: Long, url: String, html: String) -> Boolean,
    onBookDetected: (requestId: Long, book: Identifier.Book) -> Unit,
    onFailure: (requestId: Long, error: WebRequestError) -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var finishedUrl by remember { mutableStateOf<String?>(null) }
    var navigationIssued by remember { mutableStateOf(false) }
    var formSubmitted by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var rendererGone by remember { mutableStateOf(false) }
    var verification by remember { mutableStateOf(SearchVerification.None) }
    var pageHttpError by remember { mutableStateOf<SearchHttpError?>(null) }
    val showBrowser = verification == SearchVerification.InBrowser
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val resources by rememberUpdatedState(LocalResources.current)
    val currentOnPageReady by rememberUpdatedState(onPageReady)
    val currentOnBookDetected by rememberUpdatedState(onBookDetected)
    val currentOnFailure by rememberUpdatedState(onFailure)
    val initialUrl = if (request.page == 1) LinovelibConstants.BASE_URL
        else LinovelibConstants.desktopSearchRequestUrl(request.keyword, request.page)
    val cancelledMessage = if (request.page == 1) R.string.search_cancelled else R.string.load_cancelled

    fun fail(message: String) {
        if (finished) return
        finished = true
        if (!rendererGone) webView?.stopLoading()
        currentOnFailure(request.id, WebRequestError(resources.getString(R.string.search_error_title), message))
    }

    fun stopForCooldown(messageRes: Int = R.string.linovelib_request_blocked_wait): Boolean {
        val remaining = LinovelibRateLimiter.remainingCooldownMillis()
        if (remaining == 0L) return false
        val seconds = remaining / 1_000 + if (remaining % 1_000 == 0L) 0 else 1
        fail(resources.getString(messageRes, seconds))
        return true
    }

    fun reportHttpError(error: SearchHttpError) {
        val code = error.code
        val limited = code == 429
        if (limited || code == 403 || code == 503) {
            val waitMillis = LinovelibJsoup.parseRetryAfterMillis(error.retryAfter)
            val defaultWait = LinovelibRateLimiter.DEFAULT_RATE_LIMIT_COOLDOWN_MILLIS
            val pause = if (limited) waitMillis ?: defaultWait else maxOf(waitMillis ?: 0, defaultWait)
            LinovelibRateLimiter.coolDown("Web search HTTP $code", pause, blocked = !limited)
            val message = if (limited) R.string.linovelib_request_rate_limited_wait
                else R.string.linovelib_request_blocked_wait
            if (stopForCooldown(message)) return
        }
        fail(resources.getString(R.string.linovelib_search_load_error, code))
    }

    fun cancel() = fail(resources.getString(
        if (verification == SearchVerification.None) cancelledMessage else R.string.linovelib_verification_cancelled
    ))

    DisposableEffect(Unit) {
        onDispose { cancel() }
    }
    LifecycleResumeEffect(webView) {
        val view = webView
        if (!rendererGone) view?.onResume()
        onPauseOrDispose {
            if (!rendererGone && view === webView) view?.onPause()
        }
    }
    LaunchedEffect(webView, lifecycle, verification) {
        val view = webView ?: return@LaunchedEffect
        if (verification == SearchVerification.AwaitingConfirmation) return@LaunchedEffect
        val verifying = verification == SearchVerification.InBrowser
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (finished || view !== webView) return@repeatOnLifecycle
            if (!navigationIssued) {
                if (stopForCooldown()) return@repeatOnLifecycle
                navigationIssued = true
                view.loadUrl(initialUrl)
            }
            val completed = withTimeoutOrNull(if (verifying) 120.seconds else 45.seconds) {
                var lastSnapshot: String? = null
                while (!finished) {
                    val url = finishedUrl
                    if (url != null && url == view.url && LinovelibConstants.isDesktopPageUrl(url)) {
                        val raw = view.evaluateSearchScript(SEARCH_PAGE_SNAPSHOT_SCRIPT)
                        if (finished) break
                        if (raw != null && (raw != lastSnapshot || pageHttpError?.url == url) &&
                            url == finishedUrl && url == view.url
                        ) {
                            lastSnapshot = raw
                            val snapshot = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                            if (snapshot != null && snapshot["url"]?.jsonPrimitive?.contentOrNull == url) {
                                val httpError = pageHttpError?.takeIf { it.url == url }
                                when {
                                    snapshot["searchCaptcha"]?.jsonPrimitive?.booleanOrNull == true -> {
                                        pageHttpError = null
                                        if (!verifying) {
                                            verification = SearchVerification.AwaitingConfirmation
                                            break
                                        }
                                    }
                                    httpError != null -> reportHttpError(httpError)
                                    snapshot["blocked"]?.jsonPrimitive?.booleanOrNull == true -> {
                                        LinovelibRateLimiter.coolDown("Web search verification required", 60_000, blocked = true)
                                        fail(resources.getString(R.string.linovelib_request_blocked))
                                    }
                                    snapshot["blank"]?.jsonPrimitive?.booleanOrNull == true ->
                                        fail(resources.getString(R.string.linovelib_search_blank_page))
                                    request.page == 1 && !formSubmitted && snapshot["home"]?.jsonPrimitive?.booleanOrNull == true -> {
                                        if (stopForCooldown()) break
                                        formSubmitted = true
                                        finishedUrl = null
                                        if (view.evaluateSearchScript(searchFormScript(request.keyword)) != "true") {
                                            fail(resources.getString(R.string.linovelib_search_load_failed))
                                        }
                                    }
                                    request.page == 1 && formSubmitted && isBookDetailUrl(url) -> {
                                        LinovelibConstants.extractBookIdFromUrl(url)?.let { id ->
                                            finished = true
                                            currentOnBookDetected(request.id, LinovelibConstants.bookIdentifier(id))
                                        }
                                    }
                                    !verifying && !LinovelibConstants.isDesktopSearchPageUrl(url) && !isHomeUrl(url) ->
                                        fail(resources.getString(R.string.linovelib_request_redirect_error))
                                    else -> {
                                        val html = snapshot["html"]?.jsonPrimitive?.contentOrNull
                                        if (html != null && currentOnPageReady(request.id, url, html)) finished = true
                                    }
                                }
                            }
                        }
                    }
                    if (!finished) delay(1.seconds)
                }
                true
            }
            if (completed == null) {
                val httpError = pageHttpError?.takeIf { it.url == view.url }
                if (httpError != null) reportHttpError(httpError)
                else fail(resources.getString(
                    if (verifying) R.string.linovelib_verification_timeout else R.string.linovelib_search_load_failed
                ))
            }
        }
    }

    BackHandler(enabled = showBrowser && !finished, onBack = ::cancel)
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            // 保留网页的布局尺寸和会话，确认前放到屏幕外，不遮挡原生加载动画或手势。
            val overlay = measurable.measure(constraints)
            layout(overlay.width, overlay.height) {
                overlay.place(if (showBrowser) 0 else -overlay.width, 0)
            }
        }.then(
            // 覆盖层的空白处也不能点到底下的列表，但不消费传给 WebView 的手势。
            if (showBrowser) Modifier.pointerInput(Unit) { awaitCancellation() } else Modifier
        )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                if (showBrowser) {
                    TopAppBar(
                        title = { Text(stringResource(R.string.linovelib_web_search_title)) },
                        navigationIcon = { LinovelibWebCloseButton(::cancel) }
                    )
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (showBrowser) {
                    Text(
                        text = stringResource(R.string.linovelib_search_verification_hint),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { context ->
                        FrameLayout(context).apply {
                            val browser = WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowContentAccess = false
                                settings.allowFileAccess = false
                                settings.userAgentString = UserAgentGenerator.generateDesktop(settings.userAgentString)
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                webViewClient = object : WebViewClient() {
                                    private fun isAllowed(url: String, allowSearchRedirect: Boolean): Boolean =
                                        LinovelibConstants.isDesktopPageUrl(url) && (
                                            LinovelibConstants.isDesktopSearchPageUrl(url) ||
                                                verification == SearchVerification.InBrowser ||
                                                (allowSearchRedirect && (formSubmitted || request.page > 1)) ||
                                                (request.page == 1 && if (formSubmitted) isBookDetailUrl(url) else isHomeUrl(url))
                                            )

                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        if (!request.isForMainFrame) return false
                                        // 手动验证只允许当前搜索站点，提交后仍校验关键词和页码。
                                        if (finished || (request.hasGesture() && verification != SearchVerification.InBrowser)) return true
                                        if (isAllowed(request.url.toString(), allowSearchRedirect = request.isRedirect)) return false
                                        fail(resources.getString(R.string.linovelib_request_redirect_error))
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                        finishedUrl = null
                                        pageHttpError = null
                                        // POST 不会触发 shouldOverrideUrlLoading，仍在这里检查主框架来源。
                                        if (!isAllowed(url, allowSearchRedirect = true)) {
                                            fail(resources.getString(R.string.linovelib_request_redirect_error))
                                        }
                                    }

                                    override fun onPageFinished(view: WebView, url: String) {
                                        if (!finished && LinovelibConstants.isDesktopPageUrl(url) && view.url == url) finishedUrl = url
                                    }

                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) fail(resources.getString(R.string.linovelib_search_load_error, error.errorCode))
                                    }

                                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                        if (finished || !request.isForMainFrame) return
                                        val code = response.statusCode
                                        val error = SearchHttpError(
                                            request.url.toString(), code,
                                            response.responseHeaders?.entries
                                                ?.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value
                                        )
                                        // 验证表单可能随 403/503 返回；先看页面，429 仍立即按限流处理。
                                        if (code == 403 || code == 503) pageHttpError = error
                                        else reportHttpError(error)
                                    }

                                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                        rendererGone = true
                                        fail(resources.getString(R.string.linovelib_search_load_failed))
                                        return true
                                    }
                                }
                            }
                            addView(browser, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                            webView = browser
                        }
                    },
                    update = { container ->
                        val browser = container.getChildAt(0) as WebView
                        browser.isFocusable = showBrowser
                        browser.isFocusableInTouchMode = showBrowser
                        browser.importantForAccessibility = if (showBrowser) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        if (!showBrowser) browser.clearFocus()
                    },
                    onRelease = { container ->
                        val browser = container.getChildAt(0) as WebView
                        webView = null
                        container.removeView(browser)
                        if (!rendererGone) browser.stopLoading()
                        browser.destroy()
                    }
                )
            }
        }
    }
    if (!finished && verification == SearchVerification.AwaitingConfirmation) {
        LinovelibVerificationDialog(
            onConfirm = {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
                verification = SearchVerification.InBrowser
                onVerificationBrowserOpened()
            },
            onDismiss = ::cancel,
            messageRes = R.string.linovelib_search_verification_message
        )
    }
}

private enum class SearchVerification { None, AwaitingConfirmation, InBrowser }

private data class SearchHttpError(val url: String, val code: Int, val retryAfter: String?)

private fun isHomeUrl(url: String): Boolean = URI(url).run { rawPath in listOf("", "/") && rawQuery == null }

private val BOOK_DETAIL_PATH = Regex("/novel/\\d+\\.html")
private fun isBookDetailUrl(url: String): Boolean = BOOK_DETAIL_PATH.matches(URI(url).rawPath.orEmpty())

private suspend fun WebView.evaluateSearchScript(script: String): String? = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { value ->
        if (continuation.isActive) continuation.resume(value)
    }
}

@Suppress("SpellCheckingInspection") // 官网表单字段名。
private fun searchFormScript(keyword: String): String = """
(function() {
    if (location.origin !== ${Json.encodeToString(LinovelibConstants.BASE_URL)} || location.pathname !== '/') return false;
    var form = document.querySelector('form[name="t_frmsearch"]');
    var input = form && form.querySelector('input[name="searchkey"]');
    if (!input || form.method.toLowerCase() !== 'post' ||
        form.action !== ${Json.encodeToString("${LinovelibConstants.BASE_URL}/S6/")}) return false;
    input.value = ${Json.encodeToString(keyword)};
    input.dispatchEvent(new Event('input', {bubbles: true}));
    form.requestSubmit();
    return true;
})()
"""

@Suppress("SpellCheckingInspection") // 官网选择器。
private val SEARCH_PAGE_SNAPSHOT_SCRIPT = $$"""
(function() {
    if (!document.body || document.readyState !== 'complete' ||
        location.origin !== $${Json.encodeToString(LinovelibConstants.BASE_URL)}) return null;
    // 在清理结果页表单之前识别可操作的搜索验证界面，不读取输入值。
    var text = document.body.innerText || '';
    function visible(node) {
        var rect = node.getBoundingClientRect();
        var style = getComputedStyle(node);
        return rect.width > 0 && rect.height > 0 && style.visibility === 'visible';
    }
    var searchCaptcha = /搜索验证|搜尋驗證|搜索驗證/.test(document.title + '\n' + text) && /验证码|驗證碼/.test(text) &&
        Array.prototype.some.call(document.querySelectorAll('input:not([type]), input[type=text], input[type=number], input[type=tel]'), visible) &&
        Array.prototype.some.call(document.querySelectorAll('button, input[type=submit], input[type=button], [role=button]'), function(node) {
            return visible(node) && /(?:验证|驗證)\s*(?:并|並)\s*(?:搜索|搜尋)/.test(node.innerText || node.value || '');
        });
    if (searchCaptcha) return {url: location.href, searchCaptcha: true};
    var blocked = !!document.querySelector('#challenge-running, #challenge-stage, #challenge-form, .cf-turnstile') ||
        /Just a moment|Attention Required|安全验证|安全驗證/i.test(document.title) ||
        (typeof window._cf_chl_opt === 'object' && !document.querySelector('.search-tips'));
    if (blocked) return {url: location.href, blocked: true};
    if (typeof document.body.innerText === 'string' && !document.body.innerText.trim() &&
        !document.querySelector('form, img, svg, canvas, iframe, video')) return {url: location.href, blank: true};
    if (location.pathname === '/') {
        return {url: location.href, home: !!document.querySelector('form[name="t_frmsearch"] input[name="searchkey"]')};
    }
    if (!/^\/S6(?:\/(?:[^/]+_\d+\.html)?)?$/.test(location.pathname) &&
        !/^\/search\/[^/]+_\d+\.html$/.test(location.pathname)) return {url: location.href};
    var page = document.documentElement.cloneNode(true);
    page.querySelectorAll('script, style, form, input, textarea, button, iframe, header, footer').forEach(function(node) {
        node.remove();
    });
    var html = page.outerHTML;
    return {url: location.href, html: html.length <= 1048576 ? html : null};
})()
"""
