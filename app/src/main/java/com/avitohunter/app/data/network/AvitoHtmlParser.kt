package com.avitohunter.app.data.network

import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.ParsedListingSummary

interface AvitoHtmlParser {
    fun isCaptchaOrBlockPage(html: String, finalUrl: String): Boolean
    fun parseSearchResults(html: String, baseUrl: String = "https://www.avito.ru"): List<ParsedListingSummary>
    fun parseListingDetails(html: String, summary: ParsedListingSummary): ParsedListingDetails
}
