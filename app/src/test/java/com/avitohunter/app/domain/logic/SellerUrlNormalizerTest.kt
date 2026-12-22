package com.avitohunter.app.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SellerUrlNormalizerTest {

    @Test
    fun `normalizes desktop mobile and bare user profile urls to identical canonical key`() {
        val urls = listOf(
            "https://www.avito.ru/user/a1b2c3d4e5f6/profile?src=sharing&id=12345",
            "http://m.avito.ru/user/A1B2C3D4E5F6/profile/all?sellerId=999#reviews",
            "avito.ru/user/a1b2c3d4e5f6/",
            "https://mobile.avito.ru/user/a1b2c3d4e5f6"
        )

        urls.forEach { url ->
            assertEquals("avito.ru/user/a1b2c3d4e5f6", SellerUrlNormalizer.normalize(url))
        }
    }

    @Test
    fun `normalizes brand shop and third-party marketplace seller profile urls`() {
        assertEquals(
            "avito.ru/brands/i987654321",
            SellerUrlNormalizer.normalize("https://www.avito.ru/brands/i987654321/all/telefony?src=item")
        )
        assertEquals(
            "avito.ru/shops/iphone-center_msk",
            SellerUrlNormalizer.normalize("m.avito.ru/shops/iPhone-Center_MSK/items")
        )
        assertEquals(
            "ebay.com/usr/tech_reseller99",
            SellerUrlNormalizer.normalize("https://www.ebay.com/usr/Tech_Reseller99?_trksid=123")
        )
        assertEquals(
            "olx.ua/list/user/abc777",
            SellerUrlNormalizer.normalize("https://m.olx.ua/list/user/Abc777/?page=2")
        )
    }

    @Test
    fun `rejects invalid urls listings spoofed domains and plain names`() {
        val invalidInputs = listOf(
            "",
            "   ",
            "Иван Петров",
            "https://www.avito.ru/moskva/telefony/iphone_15_pro_123456789",
            "https://fakeavito.ru/user/a1b2c3",
            "https://avito.ru.evil.com/user/a1b2c3",
            "https://www.avito.ru/user/",
            "https://www.avito.ru/user/profile",
            "ftp://avito.ru/user/a1b2c3",
            "https://www.avito.ru/user/a1b2 c3"
        )

        invalidInputs.forEach { invalid ->
            assertNull("Expected null for: $invalid", SellerUrlNormalizer.normalize(invalid))
        }
    }

    @Test
    fun `batch import merges without duplicates skips blank lines and counts errors`() {
        val existing = setOf("avito.ru/user/existing111")
        val rawText = """
            
            https://www.avito.ru/user/existing111/profile?src=sharing
            https://m.avito.ru/user/new222/profile
            avito.ru/user/NEW222
            https://www.avito.ru/brands/shop333/all
            просто имя продавца
            https://google.com/search?q=iphone
            
        """.trimIndent()

        val result = SellerUrlNormalizer.parseAndMergeBatch(rawText, existing)

        assertEquals(2, result.addedCount)
        assertEquals(2, result.duplicateCount)
        assertEquals(2, result.errorCount)
        assertEquals(
            listOf("avito.ru/user/new222", "avito.ru/brands/shop333"),
            result.newItems.map { it.canonicalKey }
        )
    }
}
