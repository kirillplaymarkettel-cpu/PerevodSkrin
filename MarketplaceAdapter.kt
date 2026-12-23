package com.avitohunter.app.domain.logic

interface MarketplaceAdapter {
    val id: String
    val startBrowseUrl: String
    fun isSupportedUrl(rawUrl: String): Boolean
    fun normalizeSearchUrl(rawUrl: String): String?
    fun normalizeSellerKey(rawSellerUrl: String): String?
}

object AvitoMarketplaceAdapter : MarketplaceAdapter {
    override val id: String = "avito"
    override val startBrowseUrl: String = "https://m.avito.ru/"

    override fun isSupportedUrl(rawUrl: String): Boolean =
        FilterValidator.isAvitoHost(rawUrl)

    override fun normalizeSearchUrl(rawUrl: String): String? =
        if (FilterValidator.isAvitoHost(rawUrl)) FilterValidator.normalizeAndValidateSearchUrl(rawUrl) else null

    override fun normalizeSellerKey(rawSellerUrl: String): String? =
        SellerUrlNormalizer.normalize(rawSellerUrl)
}

object GenericWebAdapter : MarketplaceAdapter {
    override val id: String = "generic_web"
    override val startBrowseUrl: String = "https://www.google.com/"

    override fun isSupportedUrl(rawUrl: String): Boolean =
        FilterValidator.normalizeAndValidateSearchUrl(rawUrl) != null

    override fun normalizeSearchUrl(rawUrl: String): String? =
        FilterValidator.normalizeAndValidateSearchUrl(rawUrl)

    override fun normalizeSellerKey(rawSellerUrl: String): String? =
        SellerUrlNormalizer.normalize(rawSellerUrl)
}

object MarketplaceRegistry {
    val adapters: List<MarketplaceAdapter> = listOf(AvitoMarketplaceAdapter, GenericWebAdapter)

    fun resolveForUrl(rawUrl: String): MarketplaceAdapter? =
        adapters.firstOrNull { it.isSupportedUrl(rawUrl) }

    fun defaultAdapter(): MarketplaceAdapter = AvitoMarketplaceAdapter
}
