package com.avitohunter.app.data.network

import com.avitohunter.app.data.io.DiagnosticLogStore
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.ParsedListingSummary
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ScrapeEngineMode
import com.avitohunter.app.domain.model.ScrapeOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object AvitoAntiBotCookieFilter {

    private val FORBIDDEN_AUTH_COOKIE_NAMES = setOf(
        "sessid",
        "auth",
        "auth_token",
        "access_token",
        "refresh_token",
        "passport",
        "l_auth",
        "session_id"
    )

    fun extractSafePairs(rawCookieHeaders: List<String>): Map<String, String> {
        val safePairs = LinkedHashMap<String, String>()
        rawCookieHeaders.forEach { header ->
            header.split(';').forEach { part ->
                val eqIndex = part.indexOf('=')
                if (eqIndex <= 0) return@forEach
                val name = part.substring(0, eqIndex).trim()
                val value = part.substring(eqIndex + 1).trim()
                if (name.isEmpty() || value.isEmpty()) return@forEach

                val lowerName = name.lowercase(Locale.ROOT)
                val isForbidden = lowerName in FORBIDDEN_AUTH_COOKIE_NAMES ||
                    lowerName.contains("sessid") ||
                    lowerName.contains("auth_token") ||
                    lowerName.contains("refresh_token")

                if (!isForbidden) {
                    safePairs[name] = value
                }
            }
        }
        return safePairs
    }
}

class AvitoScraperRepository(
    private val parser: AvitoHtmlParser = DefaultAvitoHtmlParser(),
    private val hiddenWebViewFetcher: HiddenWebViewFetcher? = null
) {

    private val inMemoryCookieJar = InMemoryAnonymousCookieJar()

    private val effectiveUserAgent: String
        get() = hiddenWebViewFetcher?.cleanMobileUserAgent ?: MOBILE_USER_AGENT

    @Volatile
    private var cachedProxySignature: String = ""

    @Volatile
    private var cachedClient: OkHttpClient? = null

    suspend fun fetchSearchListings(
        searchUrl: String,
        settings: AppSettings
    ): ScrapeOutcome<List<ParsedListingSummary>> = withContext(Dispatchers.IO) {
        when (val htmlOutcome = loadHtmlWithEngine(searchUrl, settings)) {
            is ScrapeOutcome.Success -> {
                val parsed = parser.parseSearchResults(htmlOutcome.data, searchUrl)
                if (parsed.isNotEmpty()) {
                    return@withContext ScrapeOutcome.Success(parsed)
                }

                // Запасной план 1: только если реально включён AUTO_HYBRID и доступен WebView
                if (settings.scrapeEngineMode == ScrapeEngineMode.AUTO_HYBRID &&
                    settings.proxyType == ProxyType.NONE &&
                    hiddenWebViewFetcher != null
                ) {
                    DiagnosticLogStore.log("SCRAPER", "0 items via primary -> trying fallback WebView for ${searchUrl.take(65)}")
                    when (val wvOutcome = executeHiddenWebViewGet(searchUrl)) {
                        is ScrapeOutcome.Success -> {
                            val wvParsed = parser.parseSearchResults(wvOutcome.data, searchUrl)
                            if (wvParsed.isNotEmpty()) {
                                return@withContext ScrapeOutcome.Success(wvParsed)
                            }
                        }
                        is ScrapeOutcome.CaptchaOrBlock -> return@withContext wvOutcome
                        is ScrapeOutcome.NetworkError -> Unit
                    }
                }

                // Запасной план 2: не дёргаем альтернативный хост, если основной уже вернул полный HTML (HTTP 200) или выбран HTTP_ONLY
                val altUrl = buildAlternateAvitoHostUrl(searchUrl)
                val looksLikeEmptyShell = htmlOutcome.data.length < 100_000
                if (altUrl != null &&
                    looksLikeEmptyShell &&
                    settings.scrapeEngineMode != ScrapeEngineMode.HTTP_ONLY
                ) {
                    DiagnosticLogStore.log("SCRAPER", "empty shell (${htmlOutcome.data.length}b) -> trying alt Avito host")
                    when (val altOutcome = loadHtmlWithEngine(altUrl, settings)) {
                        is ScrapeOutcome.Success -> {
                            val altParsed = parser.parseSearchResults(altOutcome.data, altUrl)
                            return@withContext ScrapeOutcome.Success(altParsed)
                        }
                        is ScrapeOutcome.CaptchaOrBlock -> return@withContext altOutcome
                        is ScrapeOutcome.NetworkError -> Unit
                    }
                }

                ScrapeOutcome.Success(emptyList())
            }
            is ScrapeOutcome.CaptchaOrBlock -> htmlOutcome
            is ScrapeOutcome.NetworkError -> htmlOutcome
        }
    }

    private fun buildAlternateAvitoHostUrl(url: String): String? {
        return when {
            url.startsWith("https://m.avito.ru/", ignoreCase = true) ->
                "https://www.avito.ru/" + url.substring("https://m.avito.ru/".length)
            url.startsWith("https://www.avito.ru/", ignoreCase = true) ->
                "https://m.avito.ru/" + url.substring("https://www.avito.ru/".length)
            else -> null
        }
    }

    suspend fun fetchListingDetails(
        summary: ParsedListingSummary,
        settings: AppSettings
    ): ScrapeOutcome<ParsedListingDetails> = withContext(Dispatchers.IO) {
        when (val htmlOutcome = loadHtmlWithEngine(summary.listingUrl, settings)) {
            is ScrapeOutcome.Success -> {
                val parsed = parser.parseListingDetails(htmlOutcome.data, summary)
                ScrapeOutcome.Success(parsed)
            }
            is ScrapeOutcome.CaptchaOrBlock -> htmlOutcome
            is ScrapeOutcome.NetworkError -> htmlOutcome
        }
    }

    fun importAntiBotCookies(rawCookieHeaders: List<String>, targetDomain: String = "avito.ru"): Int {
        val safePairs = AvitoAntiBotCookieFilter.extractSafePairs(rawCookieHeaders)
        if (safePairs.isEmpty()) return 0

        val expiresAt = System.currentTimeMillis() + IMPORTED_COOKIE_TTL_MS
        val cookies = safePairs.mapNotNull { (name, value) ->
            runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(targetDomain)
                    .path("/")
                    .expiresAt(expiresAt)
                    .secure()
                    .build()
            }.getOrNull()
        }
        inMemoryCookieJar.putDomainCookies(targetDomain, cookies)
        return cookies.size
    }

    fun clearAnonymousSession() {
        inMemoryCookieJar.clear()
    }

    private suspend fun loadHtmlWithEngine(
        url: String,
        settings: AppSettings
    ): ScrapeOutcome<String> {
        val canUseWebView = hiddenWebViewFetcher != null && settings.proxyType == ProxyType.NONE
        return when (settings.scrapeEngineMode) {
            ScrapeEngineMode.WEBVIEW_ONLY -> {
                if (canUseWebView) executeHiddenWebViewGet(url) else executeAnonymousGet(url, settings)
            }

            ScrapeEngineMode.HTTP_ONLY -> executeAnonymousGet(url, settings)

            ScrapeEngineMode.AUTO_HYBRID -> {
                val httpOutcome = executeAnonymousGet(url, settings)
                // При HTTP 429 / 439 (антибот/лимит частоты IP) не добиваем сервер повторным WebView-запросом
                if (httpOutcome is ScrapeOutcome.CaptchaOrBlock &&
                    httpOutcome.httpCode != 429 &&
                    httpOutcome.httpCode != 439 &&
                    canUseWebView
                ) {
                    val wvOutcome = executeHiddenWebViewGet(url)
                    // Если скрытый WebView тоже не пробил защиту или не успел, сохраняем исходный CaptchaOrBlock,
                    // чтобы пользователь увидел кнопку «Пройти капчу», а не тупиковую ошибку сети!
                    if (wvOutcome is ScrapeOutcome.NetworkError) {
                        httpOutcome
                    } else {
                        wvOutcome
                    }
                } else {
                    httpOutcome
                }
            }
        }
    }

    private suspend fun executeHiddenWebViewGet(url: String): ScrapeOutcome<String> {
        val fetcher = hiddenWebViewFetcher ?: return ScrapeOutcome.NetworkError("WebView недоступен")
        return when (val result = fetcher.fetchPage(url)) {
            is HiddenWebViewResult.Failed -> {
                DiagnosticLogStore.log("WV_GET", "FAIL http=${result.httpCode} reason=${result.reason} url=${url.take(65)}")
                if (result.httpCode == 403 || result.httpCode == 429 || result.httpCode == 439) {
                    ScrapeOutcome.CaptchaOrBlock(
                        httpCode = result.httpCode,
                        reason = "WebView HTTP ${result.httpCode}",
                        blockedUrl = result.url.ifBlank { url }
                    )
                } else {
                    ScrapeOutcome.NetworkError(result.reason)
                }
            }
            is HiddenWebViewResult.Loaded -> {
                val page = result.page
                DiagnosticLogStore.log("WV_GET", "OK http=${page.httpStatusCode} len=${page.html.length} final=${page.finalUrl.take(70)}")
                if (page.httpStatusCode == 429 || page.httpStatusCode == 439 || page.httpStatusCode == 403) {
                    return ScrapeOutcome.CaptchaOrBlock(
                        httpCode = page.httpStatusCode,
                        reason = "WebView HTTP ${page.httpStatusCode}",
                        blockedUrl = page.finalUrl
                    )
                }
                if (parser.isCaptchaOrBlockPage(page.html, page.finalUrl)) {
                    return ScrapeOutcome.CaptchaOrBlock(
                        httpCode = page.httpStatusCode,
                        reason = "WebView: Проверка IP / Капча",
                        blockedUrl = page.finalUrl
                    )
                }
                ScrapeOutcome.Success(page.html)
            }
        }
    }

    private fun executeAnonymousGet(
        url: String,
        settings: AppSettings
    ): ScrapeOutcome<String> {
        val client = getOrCreateClient(settings)
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", effectiveUserAgent)
            .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
            )
            .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.5,en;q=0.3")
            .header("Upgrade-Insecure-Requests", "1")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val code = response.code
                val finalUrl = response.request.url.toString()

                DiagnosticLogStore.log("HTTP_GET", "code=$code final=${finalUrl.take(70)}")
                if (code == 429 || code == 439 || code == 403) {
                    return ScrapeOutcome.CaptchaOrBlock(
                        httpCode = code,
                        reason = "HTTP $code",
                        blockedUrl = finalUrl
                    )
                }
                if (!response.isSuccessful) {
                    return ScrapeOutcome.NetworkError("HTTP $code")
                }

                val body = response.body?.string().orEmpty()
                if (parser.isCaptchaOrBlockPage(body, finalUrl)) {
                    DiagnosticLogStore.log("HTTP_GET", "CAPTCHA detected len=${body.length} final=${finalUrl.take(70)}")
                    return ScrapeOutcome.CaptchaOrBlock(
                        httpCode = code,
                        reason = "Проверка IP / Капча",
                        blockedUrl = finalUrl
                    )
                }

                ScrapeOutcome.Success(body)
            }
        } catch (e: IOException) {
            DiagnosticLogStore.log("HTTP_GET", "IOException: ${e.message}")
            ScrapeOutcome.NetworkError(e.message ?: "Ошибка сети")
        } catch (e: IllegalArgumentException) {
            ScrapeOutcome.NetworkError(e.message ?: "Некорректная ссылка")
        }
    }

    @Synchronized
    private fun getOrCreateClient(settings: AppSettings): OkHttpClient {
        val signature = "${settings.proxyType}|${settings.proxyHost}|${settings.proxyPort}|${settings.proxyUsername}|${settings.proxyPassword.hashCode()}"
        val existing = cachedClient
        if (existing != null && signature == cachedProxySignature) {
            return existing
        }

        val builder = OkHttpClient.Builder()
            .cookieJar(inMemoryCookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)

        if (settings.proxyType != ProxyType.NONE &&
            settings.proxyHost.isNotBlank() &&
            settings.proxyPort != null &&
            settings.proxyPort in 1..65535
        ) {
            val host = settings.proxyHost.trim()
            val port = settings.proxyPort
            val javaProxyType = when (settings.proxyType) {
                ProxyType.HTTP -> Proxy.Type.HTTP
                ProxyType.SOCKS5 -> Proxy.Type.SOCKS
                ProxyType.NONE -> Proxy.Type.DIRECT
            }
            builder.proxy(Proxy(javaProxyType, InetSocketAddress(host, port)))

            if (settings.proxyUsername.isNotBlank()) {
                when (settings.proxyType) {
                    ProxyType.HTTP -> {
                        Authenticator.setDefault(null)
                        val credential = Credentials.basic(settings.proxyUsername, settings.proxyPassword)
                        builder.proxyAuthenticator { _, response ->
                            if (response.request.header("Proxy-Authorization") != null) {
                                null
                            } else {
                                response.request.newBuilder()
                                    .header("Proxy-Authorization", credential)
                                    .build()
                            }
                        }
                    }

                    ProxyType.SOCKS5 -> {
                        val user = settings.proxyUsername
                        val pass = settings.proxyPassword.toCharArray()
                        Authenticator.setDefault(object : Authenticator() {
                            override fun getPasswordAuthentication(): PasswordAuthentication? {
                                return if (requestingHost.equals(host, ignoreCase = true) &&
                                    requestingPort == port
                                ) {
                                    PasswordAuthentication(user, pass)
                                } else {
                                    null
                                }
                            }
                        })
                    }

                    ProxyType.NONE -> Authenticator.setDefault(null)
                }
            } else {
                Authenticator.setDefault(null)
            }
        } else {
            Authenticator.setDefault(null)
        }

        val created = builder.build()
        cachedClient = created
        cachedProxySignature = signature
        return created
    }

    private class InMemoryAnonymousCookieJar : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

        private fun bucketKey(host: String): String {
            val lower = host.lowercase(Locale.ROOT)
            val parts = lower.split('.')
            return if (parts.size >= 2) {
                "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
            } else {
                lower
            }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val key = bucketKey(url.host)
            val list = store.getOrPut(key) { mutableListOf() }
            synchronized(list) {
                cookies.forEach { incoming ->
                    list.removeAll { it.name == incoming.name && it.path == incoming.path }
                    if (incoming.expiresAt > System.currentTimeMillis()) {
                        list.add(incoming)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val key = bucketKey(url.host)
            val list = store[key] ?: return emptyList()
            return synchronized(list) {
                list.removeAll { it.expiresAt <= now }
                list.toList()
            }
        }

        fun putDomainCookies(domain: String, cookies: List<Cookie>) {
            val key = bucketKey(domain)
            val list = store.getOrPut(key) { mutableListOf() }
            synchronized(list) {
                cookies.forEach { incoming ->
                    list.removeAll { it.name == incoming.name }
                    list.add(incoming)
                }
            }
        }

        fun clear() = store.clear()
    }

    companion object {
        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

        private const val IMPORTED_COOKIE_TTL_MS = 12L * 60L * 60L * 1_000L
    }
}
