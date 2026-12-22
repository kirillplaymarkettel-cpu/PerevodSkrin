package com.avitohunter.app.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume

data class HiddenWebViewPage(
    val html: String,
    val finalUrl: String,
    val httpStatusCode: Int
)

sealed interface HiddenWebViewResult {
    data class Loaded(val page: HiddenWebViewPage) : HiddenWebViewResult
    data class Failed(val reason: String, val httpCode: Int? = null, val url: String = "") : HiddenWebViewResult
}

/**
 * Скрытый браузерный загрузчик на базе системного Chromium WebView.
 * Использует Handler(Looper.getMainLooper()) вместо view.postDelayed(),
 * потому что неприкреплённый к окну WebView не исполняет view.postDelayed().
 */
class HiddenWebViewFetcher(private val context: Context) {

    private val fetchMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    val cleanMobileUserAgent: String by lazy {
        resolveCleanMobileUserAgent(context)
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetchPage(
        url: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MS
    ): HiddenWebViewResult = fetchMutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val mainHandler = Handler(Looper.getMainLooper())
            var webView: WebView? = null
            var capturedHttpStatus = 200
            var lastKnownUrl = url
            try {
                val result = withTimeoutOrNull(timeoutMillis) {
                    suspendCancellableCoroutine<HiddenWebViewResult> { continuation ->
                        val wv = WebView(context.applicationContext)
                        webView = wv

                        val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
                        val heightSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                        wv.measure(widthSpec, heightSpec)
                        wv.layout(0, 0, 1080, 1920)

                        wv.settings.javaScriptEnabled = true
                        wv.settings.domStorageEnabled = true
                        wv.settings.databaseEnabled = true
                        wv.settings.loadsImagesAutomatically = false
                        wv.settings.blockNetworkImage = true
                        wv.settings.userAgentString = cleanMobileUserAgent

                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                        }

                        var completed = false
                        var pollStarted = false

                        fun finishOnce(outcome: HiddenWebViewResult) {
                            if (!completed) {
                                completed = true
                                mainHandler.removeCallbacksAndMessages(null)
                                if (continuation.isActive) {
                                    continuation.resume(outcome)
                                }
                            }
                        }

                        fun extractHtmlAndFinish(view: WebView, fallbackUrl: String) {
                            if (completed || !continuation.isActive) return
                            runCatching {
                                view.evaluateJavascript(
                                    "(function(){ return document.documentElement ? document.documentElement.outerHTML : ''; })();"
                                ) { rawJsString ->
                                    val decodedHtml = decodeJsString(rawJsString)
                                    finishOnce(
                                        HiddenWebViewResult.Loaded(
                                            HiddenWebViewPage(
                                                html = decodedHtml,
                                                finalUrl = view.url ?: fallbackUrl,
                                                httpStatusCode = capturedHttpStatus
                                            )
                                        )
                                    )
                                }
                            }.onFailure { err ->
                                finishOnce(
                                    HiddenWebViewResult.Failed(
                                        reason = "JS eval error: ${err.message}",
                                        httpCode = capturedHttpStatus.takeIf { it >= 400 },
                                        url = lastKnownUrl
                                    )
                                )
                            }
                        }

                        fun pollDomUntilReady(view: WebView, effectiveUrl: String, attempt: Int) {
                            if (completed || !continuation.isActive) return
                            runCatching {
                                view.evaluateJavascript(DOM_READY_PROBE_JS) { raw ->
                                    if (completed || !continuation.isActive) return@evaluateJavascript
                                    val isReady = raw == "true"
                                    if (isReady || attempt >= MAX_DOM_POLL_ATTEMPTS) {
                                        extractHtmlAndFinish(view, effectiveUrl)
                                    } else {
                                        mainHandler.postDelayed({
                                            pollDomUntilReady(view, effectiveUrl, attempt + 1)
                                        }, DOM_POLL_INTERVAL_MS)
                                    }
                                }
                            }.onFailure {
                                extractHtmlAndFinish(view, effectiveUrl)
                            }
                        }

                        fun startPollingIfNeeded(view: WebView?, effectiveUrl: String) {
                            if (completed || view == null || pollStarted) return
                            pollStarted = true
                            lastKnownUrl = effectiveUrl
                            mainHandler.postDelayed({
                                pollDomUntilReady(view, effectiveUrl, attempt = 0)
                            }, INITIAL_SETTLE_MS)
                        }

                        wv.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                return scheme != "https" && scheme != "http"
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                if (request?.isForMainFrame == true && errorResponse != null) {
                                    capturedHttpStatus = errorResponse.statusCode
                                    lastKnownUrl = request.url?.toString() ?: lastKnownUrl
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    val desc = error?.description?.toString().orEmpty()
                                    val code = error?.errorCode ?: -1
                                    finishOnce(
                                        HiddenWebViewResult.Failed(
                                            reason = "WebView error ($code): $desc".trim(),
                                            httpCode = capturedHttpStatus.takeIf { it >= 400 },
                                            url = lastKnownUrl
                                        )
                                    )
                                }
                            }

                            override fun onPageCommitVisible(view: WebView?, commitUrl: String?) {
                                val effectiveUrl = commitUrl ?: url
                                mainHandler.postDelayed({
                                    startPollingIfNeeded(view, effectiveUrl)
                                }, FALLBACK_START_POLL_AFTER_COMMIT_MS)
                            }

                            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                startPollingIfNeeded(view, finishedUrl ?: url)
                            }
                        }

                        continuation.invokeOnCancellation {
                            mainHandler.removeCallbacksAndMessages(null)
                            destroyWebViewSafely(webView)
                            webView = null
                        }

                        wv.loadUrl(url)
                    }
                }
                result ?: HiddenWebViewResult.Failed(
                    reason = if (capturedHttpStatus == 403 || capturedHttpStatus == 429) {
                        "HTTP $capturedHttpStatus"
                    } else {
                        "Таймаут загрузки (30 с)"
                    },
                    httpCode = capturedHttpStatus.takeIf { it >= 400 },
                    url = lastKnownUrl
                )
            } finally {
                mainHandler.removeCallbacksAndMessages(null)
                runCatching { CookieManager.getInstance().flush() }
                destroyWebViewSafely(webView)
                webView = null
                delay(50L)
            }
        }
    }

    private fun decodeJsString(rawJsResult: String?): String {
        if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return ""
        return runCatching { json.decodeFromString<String>(rawJsResult) }
            .getOrDefault(rawJsResult.trim('"'))
    }

    private fun destroyWebViewSafely(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.clearHistory()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 30_000L
        private const val INITIAL_SETTLE_MS = 500L
        private const val FALLBACK_START_POLL_AFTER_COMMIT_MS = 4_000L
        private const val DOM_POLL_INTERVAL_MS = 500L
        private const val MAX_DOM_POLL_ATTEMPTS = 18

        private val DOM_READY_PROBE_JS = """
            (function() {
              try {
                if (document.querySelector('[data-marker="item"], [data-item-id], [data-marker="item-view/title-info"], [data-marker="item-view/item-description"], [data-cy="l-card"], .s-item__link, [data-marker="captcha"], [data-marker="firewall-captcha"], .firewall-container')) {
                  return true;
                }
                var txt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                if (txt.indexOf('проблем с ip') !== -1 || txt.indexOf('доступ ограничен') !== -1 || txt.indexOf('вы не робот') !== -1) {
                  return true;
                }
                return false;
              } catch (e) { return false; }
            })();
        """.trimIndent()

        fun resolveCleanMobileUserAgent(context: Context): String {
            return runCatching {
                WebSettings.getDefaultUserAgent(context.applicationContext)
                    .replace("; wv)", ")")
                    .replace("; wv;", ";")
            }.getOrDefault(AvitoScraperRepository.MOBILE_USER_AGENT)
        }
    }
}
