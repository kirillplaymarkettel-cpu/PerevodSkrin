package com.avitohunter.app.data.network

import com.avitohunter.app.data.io.DiagnosticLogStore
import com.avitohunter.app.domain.logic.AccountAgeParser
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.ParsedListingSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

class DefaultAvitoHtmlParser : AvitoHtmlParser {

    private data class ParsedRelativeDate(
        val millis: Long,
        val isApprox: Boolean
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val sellerPathInJsonRegex = Regex("\\?/(user|brands|shops)\\?/([a-zA-Z0-9._-]{3,80})")

    private val itemIdFromUrlRegex = Regex("(?:_|/|ID|itm/)([a-zA-Z0-9]{5,18})(?:\\.html|[/?#]|$)")
    private val avitoItemIdRegex = Regex("[_-](\\d{6,14})(?:\\.html|[/?#]|$)")
    private val avitoTrailingDigitsRegex = Regex("(\\d{7,14})(?:[/?#]|$)")
    private val queryIdRegex = Regex("[?&](?:itemId|id)=(\\d{7,14})(?:&|$)")
    private val digitsRegex = Regex("\\d+")
    private val strayPercentRegex = Regex("%(?![0-9A-Fa-f]{2})")
    private val whitespaceCollapseRegex = Regex("\\s+")
    private val priceNumberRegex = Regex(
        "(\\d[\\d\\s\u00A0\u202F,.]{0,14})\\s*(?:₽|руб|р\\.|€|\\$|£|₴|грн|₸|тг|zł|zl|usd|eur|uah|kzt|byn)",
        RegexOption.IGNORE_CASE
    )
    private val ratingRegex = Regex("([1-5][.,]\\d)")
    private val reviewsRegex = Regex("(\\d+)\\s*отзыв", RegexOption.IGNORE_CASE)
    private val reviewsParensRegex = Regex("[1-5][.,]\\d\\s*\\((\\d{1,6})\\)")
    private val activeListingsRegex = Regex("(\\d+)\\s*(?:активн\\w*\\s+)?объявлен", RegexOption.IGNORE_CASE)
    private val sinceRegex = Regex("(?:на\\s+авито\\s+с\\s+[^\\n<.,]+)", RegexOption.IGNORE_CASE)
    private val initialDataDoubleRegex = Regex("window\\.__initialData__\\s*=\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val initialDataSingleRegex = Regex("window\\.__initialData__\\s*=\\s*'((?:\\\\.|[^'\\\\])*)'")
    private val bgImageRegex = Regex("url\\((['\"]?)(https?://[^'\")]+|//[^'\")]+)\\1\\)", RegexOption.IGNORE_CASE)
    private val relMinutesRegex = Regex("(\\d+)\\s*(?:мин|минут\\w*)\\s+назад", RegexOption.IGNORE_CASE)
    private val relHoursRegex = Regex("(\\d+)\\s*(?:ч|час\\w*)\\s+назад", RegexOption.IGNORE_CASE)
    private val relDaysRegex = Regex("(\\d+)\\s*(?:д|дн\\w*|день)\\s+назад", RegexOption.IGNORE_CASE)
    private val todayTimeRegex = Regex("сегодня\\s+(?:в\\s+)?(\\d{1,2}):(\\d{2})", RegexOption.IGNORE_CASE)
    private val yesterdayTimeRegex = Regex("вчера\\s+(?:в\\s+)?(\\d{1,2}):(\\d{2})", RegexOption.IGNORE_CASE)
    private val dateWithMonthRegex = Regex(
        "(\\d{1,2})\\s+(январ[ья]|феврал[ья]|март[а]?|апрел[ья]|ма[йя]|июн[ья]|июл[ья]|август[а]?|сентябр[ья]|октябр[ья]|ноябр[ья]|декабр[ья])(?:\\s+(?:в\\s+)?(\\d{1,2}):(\\d{2}))?",
        RegexOption.IGNORE_CASE
    )

    override fun isCaptchaOrBlockPage(html: String, finalUrl: String): Boolean {
        val lowerUrl = finalUrl.lowercase(Locale.ROOT)
        if (lowerUrl.contains("/blocked") ||
            lowerUrl.contains("/firewall") ||
            lowerUrl.contains("captcha")
        ) {
            return true
        }

        if (html.isBlank()) return false

        val doc = Jsoup.parse(html, extractOrigin(finalUrl))

        if (doc.selectFirst("[data-marker='item']") != null ||
            doc.selectFirst("[data-marker='item-view/title-info']") != null ||
            doc.selectFirst("[data-marker='item-view/item-description']") != null ||
            doc.selectFirst("[data-cy='l-card']") != null ||
            doc.selectFirst(".s-item__link") != null
        ) {
            return false
        }

        val hasCaptchaElement = CAPTCHA_DOM_SELECTORS.any { selector ->
            doc.selectFirst(selector) != null
        }
        if (hasCaptchaElement) return true

        val titleText = doc.title().lowercase(Locale.ROOT)
        if (VISIBLE_CAPTCHA_MARKERS.any { titleText.contains(it) }) {
            return true
        }

        doc.select("script, style, noscript, template").remove()
        val visibleText = doc.body()?.text()?.lowercase(Locale.ROOT).orEmpty()
        return VISIBLE_CAPTCHA_MARKERS.any { visibleText.contains(it) }
    }

    override fun parseSearchResults(html: String, baseUrl: String): List<ParsedListingSummary> {
        val origin = extractOrigin(baseUrl)
        val doc = Jsoup.parse(html, origin)

        if (FilterValidator.isAvitoHost(baseUrl)) {
            val (domResults, domStats) = parseAvitoSearchResultsFromDom(doc, origin)
            if (domResults.isNotEmpty()) {
                val regionFiltered = filterByTaskRegion(domResults, baseUrl)
                logParsedSample("avito_dom", regionFiltered, domStats)
                return regionFiltered
            }
            val initialDataResults = parseSearchResultsFromInitialData(html, doc, origin)
            if (initialDataResults.isNotEmpty()) {
                val regionFiltered = filterByTaskRegion(initialDataResults, baseUrl)
                logParsedSample("avito_initialData", regionFiltered)
                return regionFiltered
            }
            val mobileResults = parseAvitoMobileStrictLinks(doc, origin)
            if (mobileResults.isNotEmpty()) {
                val regionFiltered = filterByTaskRegion(mobileResults, baseUrl)
                logParsedSample("avito_mobile_strict", regionFiltered)
                return regionFiltered
            }
            if (domStats != "domTotal=0") {
                DiagnosticLogStore.log("PARSE_SKIP", domStats)
            }
            logEmptyPageDiagnostics(doc, html, baseUrl)
            return emptyList()
        }

        val jsonLd = parseGenericJsonLdItems(doc, origin)
        if (jsonLd.isNotEmpty()) {
            logParsedSample("generic_jsonld", jsonLd)
            return jsonLd
        }

        val knownCards = parseKnownMarketplaceCards(doc, origin)
        if (knownCards.isNotEmpty()) {
            logParsedSample("generic_cards", knownCards)
            return knownCards
        }

        val heuristic = parseGenericHeuristicCards(doc, origin)
        if (heuristic.isNotEmpty()) {
            logParsedSample("generic_heuristic", heuristic)
        } else {
            logEmptyPageDiagnostics(doc, html, baseUrl)
        }
        return heuristic
    }

    private fun logParsedSample(branch: String, items: List<ParsedListingSummary>, extraStats: String = "") {
        val sample = items.take(2).joinToString(" | ") { item ->
            "${item.avitoItemId}:${item.priceRub}р:${item.title.take(28)}(img=${if (item.imageUrl != null) "Y" else "N"},r=${item.sellerRatingHint ?: "-"},rev=${item.sellerReviewsCountHint ?: "-"})"
        }
        val statsPart = if (extraStats.isNotBlank()) " $extraStats" else ""
        DiagnosticLogStore.log("PARSE", "branch=$branch count=${items.size}$statsPart sample=[$sample]")
    }

    private fun logEmptyPageDiagnostics(doc: Document, html: String, baseUrl: String) {
        val title = doc.title().take(70)
        val itemCards = doc.select("[data-marker='item']")
        val markerItemCnt = itemCards.size
        val dataItemIdCnt = doc.select("[data-item-id]").size
        val hasInitialData = html.contains("__initialData__")
        val hasMfeState = doc.selectFirst("script[data-mfe-state]") != null
        val firstCard = itemCards.firstOrNull()
        val cardMarkers = firstCard?.select("[data-marker]")
            ?.mapNotNull { it.attr("data-marker").trim().takeIf { m -> m.isNotEmpty() } }
            ?.distinct()
            ?.take(12)
            ?.joinToString(",")
            .orEmpty()
        val cardSnippet = firstCard?.outerHtml()
            ?.replace('\n', ' ')
            ?.replace('\r', ' ')
            ?.replace(whitespaceCollapseRegex, " ")
            ?.take(420)
            .orEmpty()
        val bodySnippet = doc.body()?.text().orEmpty().take(150)
        DiagnosticLogStore.log(
            "PARSE_EMPTY",
            "url=${baseUrl.take(65)} htmlLen=${html.length} title='$title' item=$markerItemCnt itemId=$dataItemIdCnt initData=$hasInitialData mfe=$hasMfeState cardMarkers=[$cardMarkers] card='$cardSnippet' text='$bodySnippet'"
        )
    }

    private fun parseAvitoSearchResultsFromDom(doc: Document, origin: String): Pair<List<ParsedListingSummary>, String> {
        val itemElements = doc.select("[data-marker='item']")
        if (itemElements.isEmpty()) return emptyList<ParsedListingSummary>() to "domTotal=0"

        val result = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()
        val domTotal = itemElements.size
        var skipNoLink = 0
        var skipService = 0
        var skipNoId = 0
        var skipDup = 0
        var skipNoTitle = 0
        var skipNoPrice = 0
        var loggedSkipSample = false

        fun logSkippedCardOnce(reason: String, card: Element) {
            if (loggedSkipSample) return
            loggedSkipSample = true
            val markers = card.select("[data-marker]")
                .mapNotNull { it.attr("data-marker").trim().takeIf { m -> m.isNotEmpty() } }
                .distinct()
                .take(10)
                .joinToString(",")
            val htmlSnip = card.outerHtml()
                .replace('\n', ' ')
                .replace('\r', ' ')
                .replace(whitespaceCollapseRegex, " ")
                .take(360)
            DiagnosticLogStore.log("PARSE_SKIP_SAMPLE", "reason=$reason markers=[$markers] html='$htmlSnip'")
        }

        for (el in itemElements) {
            val allCandidateLinks = el.select("a[href]").filter { a ->
                val href = normalizeHref(a.absUrl("href").ifBlank { a.attr("href") }, origin)
                href != null && !isAvitoServiceUrl(href) && extractAvitoItemId(el, href).isNotEmpty()
            }
            val linkEl = el.selectFirst("a[data-marker='item-title']")
                ?: el.selectFirst("a[itemprop='url']")?.takeIf { it.text().isNotBlank() || it.attr("title").isNotBlank() }
                ?: el.selectFirst("h1 a[href], h2 a[href], h3 a[href], h4 a[href]")
                ?: allCandidateLinks.firstOrNull { a -> a.text().trim().length >= 2 || a.attr("title").trim().length >= 2 }
                ?: el.selectFirst("a[itemprop='url']")
                ?: allCandidateLinks.firstOrNull()
            if (linkEl == null) {
                skipNoLink++
                logSkippedCardOnce("no_link", el)
                continue
            }

            val rawHref = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
            val listingUrl = normalizeHref(rawHref, origin)
            if (listingUrl == null) {
                skipNoLink++
                logSkippedCardOnce("bad_href", el)
                continue
            }
            if (isAvitoServiceUrl(listingUrl)) {
                skipService++
                continue
            }

            val itemId = extractAvitoItemId(el, listingUrl)
            if (itemId.isEmpty()) {
                skipNoId++
                logSkippedCardOnce("no_id", el)
                continue
            }
            if (!seenIds.add(itemId)) {
                skipDup++
                continue
            }

            val siblingTitle = allCandidateLinks
                .firstOrNull { a ->
                    extractAvitoItemId(el, normalizeHref(a.absUrl("href").ifBlank { a.attr("href") }, origin).orEmpty()) == itemId &&
                        (a.text().trim().length >= 2 || a.attr("title").trim().length >= 2 || a.attr("aria-label").trim().length >= 2)
                }?.let { a ->
                    a.text().trim().ifEmpty { a.attr("title").trim() }.ifEmpty { a.attr("aria-label").trim() }
                }.orEmpty()

            val beduinTitle = el.selectFirst(
                "[data-marker='titleLabelGrid'], " +
                    "[data-marker='titleLabelTopOffsetGrid'], " +
                    "[data-marker*='titleLabel'], " +
                    "[data-marker='mainVerticalContainerLeft'] [role='heading'], " +
                    "[data-marker='mainSpreadContainer/leftChildren'] [role='heading'], " +
                    "[data-marker='item/beduin-wrapper'] [data-marker*='title']"
            )?.text()?.trim().orEmpty()

            val containerFallbackTitle = el.selectFirst(
                "[data-marker='titleLabelGrid'] span, " +
                    "[data-marker='titleLabelGrid'] p, " +
                    "[data-marker='titleLabelGrid'] div, " +
                    "[data-marker='mainVerticalContainerLeft'] a[href], " +
                    "[data-marker='mainSpreadContainer/leftChildren'] a[href]"
            )?.text()?.trim().orEmpty()

            val slugFallbackTitle = extractTitleFromAvitoUrlSlug(listingUrl)

            val title = linkEl.text().trim()
                .ifEmpty { linkEl.attr("title").trim() }
                .ifEmpty { linkEl.attr("aria-label").trim() }
                .ifEmpty { siblingTitle }
                .ifEmpty { beduinTitle }
                .ifEmpty { containerFallbackTitle }
                .ifEmpty { el.selectFirst("h1, h2, h3, h4, h5, [role='heading'], p[data-marker*='title'], [data-marker*='title'], [itemprop='name']")?.text()?.trim().orEmpty() }
                .ifEmpty { el.selectFirst("meta[itemprop='name']")?.attr("content")?.trim().orEmpty() }
                .ifEmpty { el.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty() }
                .ifEmpty { el.selectFirst("img[title]")?.attr("title")?.trim().orEmpty() }
                .ifEmpty { slugFallbackTitle }
            if (title.length < 2) {
                skipNoTitle++
                logSkippedCardOnce("no_title", el)
                continue
            }

            val priceMeta = el.selectFirst("meta[itemprop='price']")?.attr("content")
            val priceElText = el.selectFirst("[data-marker='item-price'], [data-marker*='price'], [itemprop='price']")?.text()
            val priceRub = parsePriceInt(priceMeta)
                ?: parsePriceInt(priceElText)
                ?: extractCurrencyPriceOnly(el.text())
            if (priceRub == null || priceRub < 1) {
                skipNoPrice++
                continue
            }

            val imageUrl = extractImageUrl(el)

            val snippet = el.selectFirst("meta[itemprop='description']")?.attr("content")
                ?: el.selectFirst("[data-marker*='description'], [class*='description']")?.text()
                ?: el.text().take(240)

            val sellerLink = el.selectFirst("a[href*='/user/'], a[href*='/brands/'], a[href*='/shops/']")
            val sellerUrlHint = sellerLink?.let {
                normalizeHref(it.absUrl("href").ifBlank { it.attr("href") }, origin)
            }
            val sellerNameHint = el.selectFirst("[data-marker='seller-info/name'], [data-marker*='seller-link']")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: sellerLink?.text()?.trim()?.takeIf { it.length in 2..60 }

            val ratingSource = el.selectFirst("[data-marker='seller-rating/score'], [data-marker*='rating']")?.text()
                ?: el.select("[data-marker*='seller']").text()
            val sellerRatingHint = ratingRegex.find(ratingSource)
                ?.groupValues?.getOrNull(1)
                ?.replace(',', '.')
                ?.toDoubleOrNull()

            val reviewsSource = el.selectFirst("[data-marker='seller-rating/summary'], [data-marker*='rating']")?.text()
                ?: el.select("[data-marker*='seller']").text()
            val sellerReviewsHint = reviewsRegex.find(reviewsSource)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: reviewsParensRegex.find(reviewsSource)?.groupValues?.getOrNull(1)?.toIntOrNull()

            val badgeText = el.select("[data-marker*='seller'], [data-marker*='badge']").text()
                .lowercase(Locale.ROOT)
            val isCompanyHint = when {
                badgeText.contains("магазин") || badgeText.contains("компания") -> true
                badgeText.contains("частн") -> false
                else -> null
            }

            val parsedDate = extractExplicitCardDate(el)

            result.add(
                ParsedListingSummary(
                    avitoItemId = itemId,
                    title = title.take(160),
                    priceRub = priceRub,
                    listingUrl = listingUrl,
                    imageUrl = imageUrl,
                    snippet = snippet.trim().take(280),
                    sellerNameHint = sellerNameHint,
                    sellerUrlHint = sellerUrlHint,
                    sellerRatingHint = sellerRatingHint,
                    sellerReviewsCountHint = sellerReviewsHint,
                    isCompanyHint = isCompanyHint,
                    publishedAtMillisHint = parsedDate?.millis,
                    publishedTimeIsApproxHint = parsedDate?.isApprox ?: false
                )
            )
        }

        val stats = "domTotal=$domTotal skip(link=$skipNoLink,srv=$skipService,id=$skipNoId,dup=$skipDup,title=$skipNoTitle,price=$skipNoPrice)"
        return result to stats
    }

    private fun extractTitleFromAvitoUrlSlug(url: String): String {
        val lastSeg = url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
        if (lastSeg.length < 4) return ""
        val withoutId = lastSeg.replace(Regex("_\d{6,}$"), "")
        val cleaned = withoutId.replace('_', ' ').replace('-', ' ').trim()
        return if (cleaned.length >= 3 && cleaned.any(Char::isLetter)) {
            cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        } else {
            ""
        }
    }

    private fun extractAvitoItemId(container: Element, listingUrl: String): String {
        val attrId = container.attr("data-item-id").trim()
        if (attrId.length >= 6 && attrId.all(Char::isDigit)) return attrId

        val domIdDigits = container.attr("id").trim()
            .removePrefix("i")
            .takeIf { it.length >= 6 && it.all(Char::isDigit) }
        if (domIdDigits != null) return domIdDigits

        val pathOnly = listingUrl.substringBefore('?').substringBefore('#')
        val fromRegex = avitoItemIdRegex.find(pathOnly)?.groupValues?.getOrNull(1)
        if (!fromRegex.isNullOrBlank()) return fromRegex

        val trailing = avitoTrailingDigitsRegex.find(pathOnly)?.groupValues?.getOrNull(1)
        if (!trailing.isNullOrBlank()) return trailing

        val queryId = queryIdRegex.find(listingUrl)?.groupValues?.getOrNull(1)
        return queryId.orEmpty()
    }

    private fun isAvitoServiceUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("/reviews") ||
            lower.contains("/catalog") ||
            lower.contains("/user/") ||
            lower.contains("/brands/") ||
            lower.contains("/shops/") ||
            lower.contains("/profile") ||
            lower.contains("/favorites") ||
            lower.contains("/support") ||
            lower.contains("/safety") ||
            lower.contains("/info/")
    }

    private fun parseAvitoMobileStrictLinks(doc: Document, origin: String): List<ParsedListingSummary> {
        val result = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()

        val candidates = doc.select("[data-marker='item'] a[href], [data-item-id], a[href*='_']")
        for (el in candidates) {
            val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]") ?: continue
            val rawHref = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
            val listingUrl = normalizeHref(rawHref, origin) ?: continue
            if (!FilterValidator.isAvitoHost(listingUrl) || isAvitoServiceUrl(listingUrl)) continue

            val container = el.closest("[data-marker='item']")
                ?: el.closest("[data-item-id]")
                ?: el.closest("article")
                ?: el.parent()
                ?: el

            val itemId = extractAvitoItemId(container, listingUrl)
            if (itemId.length < 6 || !itemId.all(Char::isDigit) || !seenIds.add(itemId)) continue

            val title = linkEl.text().trim()
                .ifEmpty { linkEl.attr("title").trim() }
                .ifEmpty { container.selectFirst("h2, h3, h4, [data-marker*='title']")?.text()?.trim().orEmpty() }
                .ifEmpty { container.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty() }
            if (title.length < 3) continue

            val priceText = container.selectFirst("[data-marker*='price'], meta[itemprop='price'], [itemprop='price']")?.let {
                it.attr("content").ifBlank { it.text() }
            }
            val priceRub = parsePriceInt(priceText)
                ?: extractCurrencyPriceOnly(container.text())
                ?: continue
            if (priceRub < 10) continue

            val ratingText = container.selectFirst("[data-marker*='rating']")?.text().orEmpty()
            val ratingHint = ratingRegex.find(ratingText)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
            val revHint = reviewsRegex.find(ratingText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: reviewsParensRegex.find(ratingText)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val parsedDate = extractExplicitCardDate(container)

            val sellerLink = container.selectFirst("a[href*='/user/'], a[href*='/brands/'], a[href*='/shops/']")
            val sellerUrlHint = sellerLink?.let {
                normalizeHref(it.absUrl("href").ifBlank { it.attr("href") }, origin)
            }
            val imgFallback = extractImageUrl(container)
                ?: container.parent()?.let { extractImageUrl(it) }

            result.add(
                ParsedListingSummary(
                    avitoItemId = itemId,
                    title = title.take(160),
                    priceRub = priceRub,
                    listingUrl = listingUrl,
                    imageUrl = imgFallback,
                    snippet = container.text().take(240).trim(),
                    sellerNameHint = sellerLink?.text()?.trim()?.takeIf { it.length in 2..60 },
                    sellerUrlHint = sellerUrlHint,
                    sellerRatingHint = ratingHint,
                    sellerReviewsCountHint = revHint,
                    publishedAtMillisHint = parsedDate?.millis,
                    publishedTimeIsApproxHint = parsedDate?.isApprox ?: false
                )
            )
            if (result.size >= 40) break
        }
        return result
    }

    private fun parseKnownMarketplaceCards(doc: Document, origin: String): List<ParsedListingSummary> {
        val selectors = listOf(
            "[data-cy='l-card']",
            "li.s-item",
            "li.s-card",
            "[data-testid='l-card']",
            "[data-test-component='ProductOrAdCard']",
            "article"
        )

        val result = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()

        for (selector in selectors) {
            val cards = doc.select(selector)
            if (cards.isEmpty()) continue

            for (card in cards) {
                val linkEl = card.selectFirst("a.s-item__link, a[href*='/d/'], a[href*='/itm/'], a[href*='/product/'], a[href]")
                    ?: continue
                val rawHref = linkEl.absUrl("href").ifBlank { linkEl.attr("href") }
                val listingUrl = normalizeHref(rawHref, origin) ?: continue
                if (listingUrl.contains("javascript:") || listingUrl.endsWith("#")) continue

                val title = card.selectFirst("h1, h2, h3, h4, h6, .s-item__title, [data-cy='ad-card-title']")
                    ?.text()?.trim()
                    ?.takeIf { it.length >= 3 && !it.equals("Shop on eBay", ignoreCase = true) }
                    ?: linkEl.text().trim().takeIf { it.length >= 3 }
                    ?: continue

                val priceElText = card.selectFirst("[data-testid='ad-price'], .s-item__price, [class*='price'], [itemprop='price']")?.text()
                    ?: card.text()
                val priceInt = extractPriceFromText(priceElText) ?: 0

                val itemId = extractGenericItemId(listingUrl, card.attr("id"))
                if (!seenIds.add(itemId)) continue

                result.add(
                    ParsedListingSummary(
                        avitoItemId = itemId,
                        title = title.take(140),
                        priceRub = priceInt,
                        listingUrl = listingUrl,
                        imageUrl = extractImageUrl(card),
                        snippet = card.text().take(240).trim()
                    )
                )
                if (result.size >= 40) return result
            }
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }

    private fun parseGenericJsonLdItems(doc: Document, origin: String): List<ParsedListingSummary> {
        val scripts = doc.select("script[type='application/ld+json']")
        if (scripts.isEmpty()) return emptyList()

        val result = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()

        for (script in scripts) {
            val raw = script.data().trim()
            if (raw.isEmpty()) continue
            val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: continue
            collectJsonLdProducts(root, origin, result, seenIds, depth = 0)
            if (result.size >= 40) break
        }
        return result
    }

    private fun collectJsonLdProducts(
        element: JsonElement,
        origin: String,
        out: MutableList<ParsedListingSummary>,
        seenIds: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 8 || out.size >= 40) return
        when (element) {
            is JsonObject -> {
                val type = element["@type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (type.equals("Product", ignoreCase = true) || type.equals("Offer", ignoreCase = true)) {
                    val name = element["name"]?.jsonPrimitive?.contentOrNull?.trim()
                    val url = element["url"]?.jsonPrimitive?.contentOrNull?.let { normalizeHref(it, origin) }
                    val offers = element["offers"] as? JsonObject
                    val priceRaw = offers?.get("price")?.jsonPrimitive?.contentOrNull
                        ?: element["price"]?.jsonPrimitive?.contentOrNull
                    val priceInt = parsePriceInt(priceRaw) ?: 0
                    val image = element["image"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }

                    if (!name.isNullOrBlank() && !url.isNullOrBlank()) {
                        val id = extractGenericItemId(url, "")
                        if (seenIds.add(id)) {
                            out.add(
                                ParsedListingSummary(
                                    avitoItemId = id,
                                    title = name.take(140),
                                    priceRub = priceInt,
                                    listingUrl = url,
                                    imageUrl = image,
                                    snippet = element["description"]?.jsonPrimitive?.contentOrNull.orEmpty().take(200)
                                )
                            )
                        }
                    }
                }
                element.values.forEach { collectJsonLdProducts(it, origin, out, seenIds, depth + 1) }
            }
            is JsonArray -> element.forEach { collectJsonLdProducts(it, origin, out, seenIds, depth + 1) }
            else -> Unit
        }
    }

    private fun parseGenericHeuristicCards(doc: Document, origin: String): List<ParsedListingSummary> {
        val result = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()
        val links = doc.select("a[href]")

        for (a in links) {
            val title = a.text().trim()
            if (title.length !in 8..130) continue
            val rawHref = a.absUrl("href").ifBlank { a.attr("href") }
            val url = normalizeHref(rawHref, origin) ?: continue
            if (!url.startsWith(origin, ignoreCase = true)) continue

            val parentText = a.parent()?.parent()?.text().orEmpty()
            val price = extractPriceFromText(parentText) ?: continue
            val itemId = extractGenericItemId(url, "")
            if (!seenIds.add(itemId)) continue

            result.add(
                ParsedListingSummary(
                    avitoItemId = itemId,
                    title = title,
                    priceRub = price,
                    listingUrl = url,
                    imageUrl = a.parent()?.parent()?.let { extractImageUrl(it) },
                    snippet = parentText.take(200).trim()
                )
            )
            if (result.size >= 30) break
        }
        return result
    }

    private fun parseSearchResultsFromInitialData(html: String, doc: Document, origin: String): List<ParsedListingSummary> {
        val found = mutableListOf<ParsedListingSummary>()
        val seenIds = HashSet<String>()

        val match = initialDataDoubleRegex.find(html) ?: initialDataSingleRegex.find(html)
        val encoded = match?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        if (encoded != null) {
            val unescaped = encoded.replace("\\\"", "\"").replace("\\'", "'").replace("\\\\", "\\")
            val decodedJson = safeUrlDecode(unescaped) ?: unescaped
            val root = runCatching { json.parseToJsonElement(decodedJson) }.getOrNull()
            if (root != null) {
                collectItemsFromJson(root, origin, found, seenIds, depth = 0)
            }
        }
        if (found.isNotEmpty()) return found

        val mfeScripts = doc.select("script[data-mfe-state], script[type='mime/invalid'], script[type='application/json']")
        for (script in mfeScripts) {
            val raw = script.data().trim()
            if (raw.length < 100 || !raw.contains("urlPath")) continue
            val decoded = if (raw.startsWith("{") || raw.startsWith("[")) raw else safeUrlDecode(raw) ?: raw
            val root = runCatching { json.parseToJsonElement(decoded) }.getOrNull() ?: continue
            collectItemsFromJson(root, origin, found, seenIds, depth = 0)
            if (found.isNotEmpty()) return found
        }

        return found
    }

    private fun safeUrlDecode(raw: String): String? {
        return runCatching {
            val safe = strayPercentRegex.replace(raw, "%25")
            URLDecoder.decode(safe, "UTF-8")
        }.getOrNull()
    }

    private fun collectItemsFromJson(
        element: JsonElement,
        origin: String,
        out: MutableList<ParsedListingSummary>,
        seenIds: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 16 || out.size >= 60) return
        when (element) {
            is JsonObject -> {
                val idVal = element["id"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                    ?.takeIf { it.all(Char::isDigit) && it.length >= 6 }
                val titleVal = element["title"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }?.trim()
                val urlPath = element["urlPath"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                val priceVal = extractPriceFromJsonObject(element)

                if (idVal != null && !titleVal.isNullOrEmpty() && !urlPath.isNullOrEmpty() && priceVal != null && priceVal > 0) {
                    val fullUrl = normalizeHref(urlPath, origin)
                    if (fullUrl != null && !isAvitoServiceUrl(fullUrl) && seenIds.add(idVal)) {
                        val imageUrl = extractImageFromJsonItem(element)
                        val desc = element["description"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
                        val publishedMs = extractTimestampFromJson(element)
                        val ratingHint = extractRatingFromJson(element)
                        val reviewsHint = extractReviewsFromJson(element)
                        out.add(
                            ParsedListingSummary(
                                avitoItemId = idVal,
                                title = titleVal.take(160),
                                priceRub = priceVal,
                                listingUrl = fullUrl,
                                imageUrl = imageUrl,
                                snippet = desc.trim().take(280),
                                sellerRatingHint = ratingHint,
                                sellerReviewsCountHint = reviewsHint,
                                publishedAtMillisHint = publishedMs
                            )
                        )
                    }
                }
                element.values.forEach { child ->
                    collectItemsFromJson(child, origin, out, seenIds, depth + 1)
                }
            }
            is JsonArray -> {
                element.forEach { child ->
                    collectItemsFromJson(child, origin, out, seenIds, depth + 1)
                }
            }
            else -> Unit
        }
    }

    private fun extractPriceFromJsonObject(obj: JsonObject): Int? {
        val priceDetailed = obj["priceDetailed"] as? JsonObject
        if (priceDetailed != null) {
            runCatching { priceDetailed["value"]?.jsonPrimitive?.intOrNull }.getOrNull()?.let { return it }
            runCatching { priceDetailed["value"]?.jsonPrimitive?.contentOrNull }.getOrNull()?.let { parsePriceInt(it)?.let { p -> return p } }
            runCatching { priceDetailed["string"]?.jsonPrimitive?.contentOrNull }.getOrNull()?.let { parsePriceInt(it)?.let { p -> return p } }
        }
        val priceElem = obj["price"]
        if (priceElem is JsonObject) {
            runCatching { priceElem["value"]?.jsonPrimitive?.intOrNull }.getOrNull()?.let { return it }
            runCatching { priceElem["value"]?.jsonPrimitive?.contentOrNull }.getOrNull()?.let { parsePriceInt(it)?.let { p -> return p } }
        } else if (priceElem != null) {
            runCatching { priceElem.jsonPrimitive.intOrNull }.getOrNull()?.let { return it }
            runCatching { priceElem.jsonPrimitive.contentOrNull }.getOrNull()?.let { parsePriceInt(it)?.let { p -> return p } }
        }
        return null
    }

    private fun extractTimestampFromJson(obj: JsonObject): Long? {
        val raw = runCatching { obj["sortTimeStamp"]?.jsonPrimitive?.longOrNull }.getOrNull()
            ?: runCatching { obj["time"]?.jsonPrimitive?.longOrNull }.getOrNull()
            ?: return null
        if (raw <= 0L) return null
        return if (raw < 10_000_000_000L) raw * 1_000L else raw
    }

    private fun extractRatingFromJson(obj: JsonObject): Double? {
        val ratingObj = obj["rating"] as? JsonObject
        if (ratingObj != null) {
            runCatching { ratingObj["score"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.replace(',', '.')
                ?.toDoubleOrNull()
                ?.let { return it }
        }
        return null
    }

    private fun extractReviewsFromJson(obj: JsonObject): Int? {
        val ratingObj = obj["rating"] as? JsonObject
        if (ratingObj != null) {
            val summary = runCatching { ratingObj["summary"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (summary != null) {
                reviewsRegex.find(summary)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            }
            runCatching { ratingObj["count"]?.jsonPrimitive?.intOrNull }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun extractImageFromJsonItem(obj: JsonObject): String? {
        val images = obj["images"] as? JsonArray ?: obj["galleryItems"] as? JsonArray ?: return null
        val firstObj = images.firstOrNull() as? JsonObject ?: return null
        val valueObj = (firstObj["value"] as? JsonObject) ?: firstObj
        val preferredKeys = listOf("636x476", "432x324", "236x177", "208x156", "864x648", "1280x960")
        for (key in preferredKeys) {
            val url = runCatching { valueObj[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (!url.isNullOrBlank() && url.startsWith("http")) return url
        }
        return valueObj.values.firstOrNull()?.let {
            runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
        }?.takeIf { it.startsWith("http") }
    }

    override fun parseListingDetails(
        html: String,
        summary: ParsedListingSummary
    ): ParsedListingDetails {
        val origin = extractOrigin(summary.listingUrl)
        val doc = Jsoup.parse(html, origin)

        val title = doc.selectFirst("[data-marker='item-view/title-info']")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[property='og:title']")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary.title

        val priceMeta = doc.selectFirst("[data-marker='item-view/item-price']")?.attr("content")
            ?: doc.selectFirst("meta[itemprop='price']")?.attr("content")
            ?: doc.selectFirst("[data-marker='item-view/item-price']")?.text()
            ?: doc.selectFirst("[data-testid='ad-price-container']")?.text()
        val priceRub = parsePriceInt(priceMeta) ?: summary.priceRub

        val imageUrl = summary.imageUrl
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")?.takeIf { it.startsWith("http") }
            ?: extractImageUrl(doc)

        val description = doc.selectFirst("[data-marker='item-view/item-description']")?.text()?.trim()
            ?: doc.selectFirst("[data-cy='ad_description']")?.text()?.trim()
            ?: doc.selectFirst("[itemprop='description']")?.text()?.trim()
            ?: doc.selectFirst("meta[property='og:description']")?.attr("content")?.trim()
            ?: summary.snippet

        val sellerSection = doc.selectFirst("[data-marker='seller-info/summary']")
            ?: doc.selectFirst("[data-marker='seller-info']")
            ?: doc.body()

        val sellerLinkEl = sellerSection?.selectFirst(
            "a[href*='/user/'], a[href*='/brands/'], a[href*='/shops/'], a[data-marker='seller-link/link']"
        ) ?: doc.selectFirst("a[href*='/user/'], a[href*='/brands/'], a[href*='/shops/'], a[data-marker='seller-link/link']")

        val sellerUrlFromDom = sellerLinkEl?.let {
            normalizeHref(it.absUrl("href").ifBlank { it.attr("href") }, origin)
        }
        val sellerUrl = sellerUrlFromDom
            ?: summary.sellerUrlHint?.takeIf { it.isNotBlank() }
            ?: extractSellerUrlFromScripts(html, origin)
            ?: ""

        val sellerName = doc.selectFirst("[data-marker='seller-info/name']")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: sellerLinkEl?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: summary.sellerNameHint
            ?: extractHostLabel(summary.listingUrl)

        val sellerBlockText = sellerSection?.text().orEmpty()
        val sellerBlockLower = sellerBlockText.lowercase(Locale.ROOT)

        val sellerRatingText = doc.selectFirst("[data-marker='seller-rating/score']")?.text()
            ?: sellerBlockText
        val sellerRating = ratingRegex.find(sellerRatingText)
            ?.groupValues?.getOrNull(1)
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?: summary.sellerRatingHint

        val reviewsSource = doc.selectFirst("[data-marker='seller-rating/summary']")?.text()
            ?: sellerBlockText
        val sellerReviewsCount = reviewsRegex.find(reviewsSource)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: reviewsParensRegex.find(reviewsSource)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: summary.sellerReviewsCountHint

        val accountSinceText = sinceRegex.find(sellerBlockText)?.value?.trim()
        val accountAgeMonths = AccountAgeParser.parseAgeMonths(accountSinceText)

        val activeListingsCount = activeListingsRegex.find(sellerBlockText)
            ?.groupValues?.getOrNull(1)
            ?.toIntOrNull()

        val isCompanyOrShop = sellerUrl.contains("/brands/") ||
            sellerUrl.contains("/shops/") ||
            sellerBlockLower.contains("компания") ||
            sellerBlockLower.contains("магазин") ||
            (summary.isCompanyHint == true)

        val detailDateEl = doc.selectFirst("[data-marker='item-view/item-date']")
            ?: doc.selectFirst("[data-marker*='date'], time[datetime], [itemprop='datePublished']")
        val parsedDetailDate = detailDateEl?.let { extractDateFromElement(it) }
        val publishedMs = parsedDetailDate?.millis ?: summary.publishedAtMillisHint
        val publishedApprox = if (parsedDetailDate != null) {
            parsedDetailDate.isApprox
        } else {
            summary.publishedTimeIsApproxHint
        }

        return ParsedListingDetails(
            avitoItemId = summary.avitoItemId,
            title = title,
            priceRub = priceRub,
            listingUrl = summary.listingUrl,
            imageUrl = imageUrl,
            description = description,
            sellerName = sellerName,
            sellerUrl = sellerUrl,
            sellerRating = sellerRating,
            sellerReviewsCount = sellerReviewsCount,
            accountSinceText = accountSinceText,
            accountAgeMonths = accountAgeMonths,
            activeListingsCount = activeListingsCount,
            isCompanyOrShop = isCompanyOrShop,
            publishedAtMillis = publishedMs,
            publishedTimeIsApprox = publishedApprox
        )
    }

    private fun extractImageUrl(container: Element): String? {
        val metaImage = container.selectFirst("meta[itemprop='image']")?.attr("content")?.trim()
        if (!metaImage.isNullOrBlank() && metaImage.startsWith("http")) return metaImage

        val sliderMarker = container.selectFirst("[data-marker^='slider-image/image-']")
            ?.attr("data-marker")
            ?.removePrefix("slider-image/image-")
            ?.trim()
        if (!sliderMarker.isNullOrBlank() && sliderMarker.startsWith("http")) {
            return sliderMarker
        }

        val candidates = mutableListOf<String>()
        container.select("img[itemprop='image'], img[data-marker*='image'], img").forEach { img ->
            candidates.add(img.attr("src"))
            candidates.add(img.attr("data-src"))
            candidates.add(img.attr("data-lazy"))
            candidates.add(img.attr("data-original"))
            candidates.add(img.attr("srcset").substringBefore(',').trim().substringBefore(' '))
            candidates.add(img.attr("data-srcset").substringBefore(',').trim().substringBefore(' '))
        }
        container.select("source[srcset]").forEach { src ->
            candidates.add(src.attr("srcset").substringBefore(',').trim().substringBefore(' '))
        }
        container.select("[style*='background-image']").forEach { styled ->
            bgImageRegex.find(styled.attr("style"))?.groupValues?.getOrNull(2)?.let { candidates.add(it) }
        }

        for (raw in candidates) {
            val cleaned = raw.trim()
            if (cleaned.startsWith("data:")) continue
            if (cleaned.startsWith("https://") || cleaned.startsWith("http://")) return cleaned
            if (cleaned.startsWith("//")) return "https:$cleaned"
        }
        return null
    }

    private fun extractSellerUrlFromScripts(html: String, origin: String): String? {
        val decoded = safeUrlDecode(html.take(600_000)) ?: html.take(600_000)
        val match = sellerPathInJsonRegex.find(decoded) ?: return null
        val segment = match.groupValues.getOrNull(1) ?: return null
        val id = match.groupValues.getOrNull(2)?.takeIf {
            it !in setOf("profile", "all", "items", "active", "closed", "undefined", "null")
        } ?: return null
        return normalizeHref("/$segment/$id", origin)
    }

    private fun extractExplicitCardDate(container: Element): ParsedRelativeDate? {
        val dateEl = container.selectFirst(
            "[data-marker='item-date'], [data-marker*='date'], time[datetime], [itemprop='datePublished']"
        ) ?: return null
        return extractDateFromElement(dateEl)
    }

    private fun extractDateFromElement(el: Element): ParsedRelativeDate? {
        val dtAttr = el.attr("datetime").ifBlank { el.attr("content") }.trim()
        if (dtAttr.isNotEmpty()) {
            runCatching { OffsetDateTime.parse(dtAttr).toInstant().toEpochMilli() }.getOrNull()
                ?.let { return ParsedRelativeDate(millis = it, isApprox = false) }
            runCatching { Instant.parse(dtAttr).toEpochMilli() }.getOrNull()
                ?.let { return ParsedRelativeDate(millis = it, isApprox = false) }
        }
        return parseRelativeRussianDate(el.text().trim())
    }

    private fun parseRelativeRussianDate(raw: String?): ParsedRelativeDate? {
        if (raw.isNullOrBlank()) return null
        val lower = raw.lowercase(Locale.ROOT)
        val nowMs = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()

        if (lower.contains("только что") ||
            lower.contains("несколько секунд") ||
            lower.contains("меньше минуты")
        ) {
            return ParsedRelativeDate(nowMs, isApprox = false)
        }
        if (lower.contains("минуту назад")) {
            return ParsedRelativeDate(nowMs - 60_000L, isApprox = false)
        }
        relMinutesRegex.find(lower)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { mins ->
            return ParsedRelativeDate(nowMs - mins * 60_000L, isApprox = false)
        }
        todayTimeRegex.find(lower)?.let { m ->
            val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return null
            val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return null
            val ts = LocalDateTime.of(LocalDate.now(zone), LocalTime.of(h, min)).atZone(zone).toInstant().toEpochMilli()
            return ParsedRelativeDate(ts, isApprox = false)
        }
        yesterdayTimeRegex.find(lower)?.let { m ->
            val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return null
            val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return null
            val ts = LocalDateTime.of(LocalDate.now(zone).minusDays(1), LocalTime.of(h, min)).atZone(zone).toInstant().toEpochMilli()
            return ParsedRelativeDate(ts, isApprox = false)
        }
        dateWithMonthRegex.find(lower)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: return null
            val month = RUSSIAN_MONTHS[m.groupValues[2].take(3)] ?: return null
            val hasExplicitTime = !m.groupValues.getOrNull(3).isNullOrBlank()
            val h = m.groupValues.getOrNull(3)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
            val min = m.groupValues.getOrNull(4)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            val today = LocalDate.now(zone)
            val year = if (month > today.monthValue || (month == today.monthValue && day > today.dayOfMonth)) {
                today.year - 1
            } else {
                today.year
            }
            return runCatching {
                val ts = LocalDateTime.of(LocalDate.of(year, month, day), LocalTime.of(h, min))
                    .atZone(zone).toInstant().toEpochMilli()
                ParsedRelativeDate(ts, isApprox = !hasExplicitTime)
            }.getOrNull()
        }
        if (lower.contains("час назад") && relHoursRegex.find(lower) == null) {
            return ParsedRelativeDate(nowMs - 3_600_000L, isApprox = true)
        }
        relHoursRegex.find(lower)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { hrs ->
            return ParsedRelativeDate(nowMs - hrs * 3_600_000L, isApprox = true)
        }
        relDaysRegex.find(lower)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { days ->
            return ParsedRelativeDate(nowMs - days * 86_400_000L, isApprox = true)
        }
        return null
    }

    private fun extractCurrencyPriceOnly(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val currencyMatch = priceNumberRegex.find(raw)?.groupValues?.getOrNull(1) ?: return null
        return parsePriceInt(currencyMatch)
    }

    private fun extractPriceFromText(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return extractCurrencyPriceOnly(raw) ?: parsePriceInt(raw)
    }

    private fun parsePriceInt(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace("\u00A0", "").replace("\u202F", "").replace(" ", "")
        val digits = digitsRegex.find(cleaned)?.value ?: return null
        return digits.toIntOrNull()
    }

    private fun extractGenericItemId(url: String, domId: String): String {
        val cleanDomId = domId.trim()
        if (cleanDomId.length in 5..24 && cleanDomId.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            return cleanDomId
        }
        val fromUrl = itemIdFromUrlRegex.find(url)?.groupValues?.getOrNull(1)
        if (!fromUrl.isNullOrBlank()) return fromUrl
        return "u_${url.substringBefore('?').hashCode().toUInt()}"
    }

    private fun extractOrigin(url: String): String {
        return runCatching {
            val uri = URI(url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return BASE_URL
            "$scheme://$host"
        }.getOrDefault(BASE_URL)
    }

    private fun extractHostLabel(url: String): String {
        return runCatching {
            URI(url).host?.removePrefix("www.")?.removePrefix("m.") ?: "Продавец"
        }.getOrDefault("Продавец")
    }

    private fun normalizeHref(href: String, origin: String): String? {
        val trimmed = href.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$origin$trimmed"
            else -> null
        }
    }

    private fun filterByTaskRegion(items: List<ParsedListingSummary>, searchUrl: String): List<ParsedListingSummary> {
        val taskSlug = extractAvitoRegionSlug(searchUrl) ?: return items
        if (taskSlug in setOf("all", "rossiya", "russia")) return items
        val allowedSlugs = REGION_CHILD_SLUGS[taskSlug] ?: setOf(taskSlug)
        return items.filter { item ->
            val itemSlug = extractAvitoRegionSlug(item.listingUrl) ?: return@filter true
            itemSlug in allowedSlugs || itemSlug == taskSlug
        }
    }

    private fun extractAvitoRegionSlug(url: String): String? {
        val afterHost = url.substringAfter("avito.ru/", "").substringBefore('?').substringBefore('#')
        val firstSeg = afterHost.substringBefore('/').lowercase(Locale.ROOT).trim()
        if (firstSeg.isBlank() || firstSeg in setOf("items", "user", "brands", "profile", "s")) return null
        return firstSeg
    }

    companion object {
        private val REGION_CHILD_SLUGS: Map<String, Set<String>> = mapOf(
            "krasnodar" to setOf(
                "krasnodar", "yablonovskiy", "enem", "novaya_adygeya", "tlyustenhabl",
                "adygeysk", "takhtamukay", "dinskaya", "novotitarovskaya", "elizavetinskaya",
                "starokorsunskaya", "yuzhnyy", "afipskiy", "severskaya", "znamenka"
            ),
            "krasnodarskiy_kray" to setOf(
                "krasnodarskiy_kray", "krasnodar", "sochi", "novorossiysk", "anapa", "armavir",
                "gelendzhik", "tuapse", "eysk", "kropotkin", "slavyansk-na-kubani", "tikhoretsk",
                "timashevsk", "belorechensk", "goryachiy_klyuch", "labinsk", "krymsk", "korenovsk",
                "abinsk", "apsheronsk", "temryuk", "ust-labinsk", "kurganinsk", "gulkevichi",
                "primorsko-akhtarsk", "krasnoarmeyskaya", "dinskaya", "severskaya", "leningradskaya",
                "yablonovskiy", "enem", "novaya_adygeya", "tlyustenhabl", "adygeysk",
                "novotitarovskaya", "elizavetinskaya", "starokorsunskaya", "afipskiy"
            ),
            "moskovskaya_oblast" to setOf(
                "moskovskaya_oblast", "moskva", "balashikha", "podolsk", "khimki", "mytischi",
                "korolev", "lyubertsy", "krasnogorsk", "odintsovo", "domodedovo", "schelkovo",
                "serpukhov", "ramenskoe", "dolgoprudnyy", "reutov", "pushkino", "zhukovskiy"
            ),
            "rostovskaya_oblast" to setOf(
                "rostovskaya_oblast", "rostov-na-donu", "taganrog", "shakhty", "volgodonsk",
                "novocherkassk", "bataysk", "novoshahtinsk", "kamensk-shahtinskiy", "azov"
            )
        )

        private const val BASE_URL = "https://www.avito.ru"

        private val RUSSIAN_MONTHS = mapOf(
            "янв" to 1, "фев" to 2, "мар" to 3, "апр" to 4, "май" to 5, "мая" to 5,
            "июн" to 6, "июл" to 7, "авг" to 8, "сен" to 9, "окт" to 10, "ноя" to 11, "дек" to 12
        )

        private val CAPTCHA_DOM_SELECTORS = listOf(
            "[data-marker='captcha']",
            "[data-marker='firewall-captcha']",
            ".firewall-container",
            "form[action*='captcha']",
            "iframe[src*='captcha']"
        )

        private val VISIBLE_CAPTCHA_MARKERS = listOf(
            "доступ ограничен: проблема с ip",
            "страница не загрузилась из-за проблем с ip",
            "доступ ограничен",
            "подтвердите, что вы не робот",
            "вы не робот",
            "подозрительная активность",
            "слишком много запросов",
            "проверка браузера"
        )
    }
}
