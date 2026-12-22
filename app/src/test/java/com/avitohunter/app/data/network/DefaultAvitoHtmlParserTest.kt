package com.avitohunter.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultAvitoHtmlParserTest {

    private val parser = DefaultAvitoHtmlParser()

    @Test
    fun `does not trigger false captcha when normal search page mentions recaptcha or geetest in scripts`() {
        val normalSearchHtml = """
            <html>
              <head>
                <title>Купить iPhone 15 Pro — Авито</title>
                <script>window.__CAPTCHA_CONFIG__ = { provider: "geetest", fallback: "hcaptcha", key: "recaptcha" };</script>
              </head>
              <body>
                <div data-marker="item" data-item-id="4012345678">
                  <a data-marker="item-title" href="/krasnodar/telefony/iphone_15_pro_4012345678">iPhone 15 Pro 256</a>
                  <meta itemprop="price" content="78500" />
                </div>
              </body>
            </html>
        """.trimIndent()

        assertFalse(
            parser.isCaptchaOrBlockPage(
                normalSearchHtml,
                "https://www.avito.ru/krasnodar/telefony?q=iphone+15+pro"
            )
        )
        val parsed = parser.parseSearchResults(normalSearchHtml)
        assertEquals(1, parsed.size)
        assertEquals("4012345678", parsed.first().avitoItemId)
        assertEquals(78_500, parsed.first().priceRub)
    }

    @Test
    fun `does not trigger false captcha on normal item details page with captcha scripts`() {
        val normalItemHtml = """
            <html>
              <head><script>var captcha = "hcaptcha";</script></head>
              <body>
                <h1 data-marker="item-view/title-info">iPhone 15 Pro 256 ГБ</h1>
                <div data-marker="item-view/item-description">Личный телефон, АКБ 91%</div>
              </body>
            </html>
        """.trimIndent()

        assertFalse(
            parser.isCaptchaOrBlockPage(
                normalItemHtml,
                "https://www.avito.ru/krasnodar/telefony/iphone_15_pro_4012345678"
            )
        )
    }

    @Test
    fun `detects real block page by url marker or visible firewall text`() {
        val blockHtml = """
            <html>
              <head><title>Доступ ограничен: проблема с IP</title></head>
              <body>
                <div class="firewall-container">
                  <h1>Доступ ограничен: проблема с IP</h1>
                  <p>Подтвердите, что вы не робот</p>
                </div>
              </body>
            </html>
        """.trimIndent()

        assertTrue(parser.isCaptchaOrBlockPage(blockHtml, "https://www.avito.ru/krasnodar/telefony"))
        assertTrue(parser.isCaptchaOrBlockPage("<html><body></body></html>", "https://www.avito.ru/blocked"))
    }

    @Test
    fun `parses generic marketplace cards from OLX and eBay pages`() {
        val olxHtml = """
            <html><body>
              <div data-cy="l-card" id="olx998877">
                <a href="/d/obyavlenie/iphone-15-pro-ID998877.html">
                  <h4>iPhone 15 Pro 256GB</h4>
                </a>
                <p data-testid="ad-price">35 000 грн.</p>
                <img src="https://ireland.apollo.olxcdn.com/photo1.jpg" />
              </div>
            </body></html>
        """.trimIndent()

        val items = parser.parseSearchResults(olxHtml, "https://www.olx.ua/elektronika/")
        assertEquals(1, items.size)
        assertEquals("iPhone 15 Pro 256GB", items.first().title)
        assertEquals(35_000, items.first().priceRub)
        assertEquals("https://www.olx.ua/d/obyavlenie/iphone-15-pro-ID998877.html", items.first().listingUrl)
    }

    @Test
    fun `extracts Avito thumbnail from slider-image data-marker when img src is lazy`() {
        val html = """
            <html><body>
              <div data-marker="item" data-item-id="4455667788">
                <a data-marker="item-title" href="/krasnodar/avtomobili/haval_h3_4455667788">HAVAL H3 2026</a>
                <meta itemprop="price" content="2949000" />
                <li data-marker="slider-image/image-https://80.img.avito.st/image/1/haval.jpg"></li>
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodar/avtomobili")
        assertEquals(1, items.size)
        assertEquals("https://80.img.avito.st/image/1/haval.jpg", items.first().imageUrl)
    }

    @Test
    fun `parses mobile Avito card without data-item-id attribute and extracts rating reviews and image`() {
        val html = """
            <html><body>
              <div data-marker="item">
                <a href="/krasnodar/telefony/iphone_15_pro_256gb_4987654321?context=abc">
                  <h3>iPhone 15 Pro 256 ГБ</h3>
                </a>
                <span data-marker="item-price">74 900 ₽</span>
                <div data-marker="seller-info">
                  <a href="/user/abc123def">Алексей</a>
                  <span data-marker="seller-rating/score">4,9</span>
                  <span data-marker="seller-rating/summary">128 отзывов</span>
                </div>
                <span data-marker="item-date">5 минут назад</span>
                <img data-src="https://40.img.avito.st/image/1/iphone15.jpg" />
              </div>
              <div data-marker="item">
                <a href="/krasnodar/telefony/samsung_s24_4987654322">Samsung S24 128</a>
                <span>55 000 ₽</span>
                <img src="https://40.img.avito.st/image/1/s24.jpg" />
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://m.avito.ru/krasnodar/telefony")
        assertEquals(2, items.size)
        assertEquals("4987654321", items[0].avitoItemId)
        assertEquals(74_900, items[0].priceRub)
        assertEquals("https://40.img.avito.st/image/1/iphone15.jpg", items[0].imageUrl)
        assertEquals(4.9, items[0].sellerRatingHint ?: 0.0, 0.01)
        assertEquals(128, items[0].sellerReviewsCountHint)
        assertTrue(items[0].publishedAtMillisHint != null)
        assertEquals("4987654322", items[1].avitoItemId)
        assertEquals("https://40.img.avito.st/image/1/s24.jpg", items[1].imageUrl)
    }

    @Test
    fun `parses initialData JSON safely even with stray percent sign`() {
        val html = """
            <html><body>
              <script>window.__initialData__ = "%7B%22catalog%22%3A%7B%22items%22%3A%5B%7B%22id%22%3A5123456789%2C%22title%22%3A%22iPhone+14+100%25+AKB%22%2C%22urlPath%22%3A%22%2Fkrasnodar%2Ftelefony%2Fiphone_14_5123456789%22%2C%22priceDetailed%22%3A%7B%22value%22%3A42000%7D%7D%5D%7D%7D";</script>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodar/telefony")
        assertEquals(1, items.size)
        assertEquals("5123456789", items.first().avitoItemId)
        assertEquals(42_000, items.first().priceRub)
    }

    @Test
    fun `skips malformed Avito item cards while keeping valid ones and parses short date`() {
        val html = """
            <html><body>
              <div data-marker="item">
                <a href="/krasnodar/telefony/valid_iphone_4999999991">iPhone 13 128</a>
                <span data-marker="item-price">39 990 ₽</span>
                <span data-marker="item-date">минуту назад</span>
              </div>
              <div data-marker="item">
                <span>Реклама без ссылки</span>
              </div>
              <div data-marker="item">
                <a href="/krasnodar/telefony/no_price_4999999992">iPhone без цены</a>
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodar/telefony")
        assertEquals(1, items.size)
        assertEquals("4999999991", items.first().avitoItemId)
        assertTrue(items.first().publishedAtMillisHint != null)
    }

    @Test
    fun `marks rounded relative hours date as approx and extracts title from sibling link`() {
        val html = """
            <html><body>
              <div data-marker="item">
                <a href="/krasnodar/telefony/iphone_15_5012345678"><img src="https://40.img.avito.st/image/1/p.jpg" /></a>
                <a href="/krasnodar/telefony/iphone_15_5012345678">iPhone 15 128 ГБ</a>
                <span data-marker="item-price">48 000 ₽</span>
                <span data-marker="item-date">2 часа назад</span>
              </div>
              <div data-marker="item">
                <a href="/krasnodar/telefony/pixel_8_5012345679">Pixel 8 256 ГБ</a>
                <span data-marker="item-price">35 000 ₽</span>
                <span data-marker="item-date">10 минут назад</span>
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodar/telefony")
        assertEquals(2, items.size)
        assertEquals("iPhone 15 128 ГБ", items[0].title)
        assertTrue(items[0].publishedAtMillisHint != null)
        assertTrue(items[0].publishedTimeIsApproxHint)
        assertEquals("Pixel 8 256 ГБ", items[1].title)
        assertTrue(items[1].publishedAtMillisHint != null)
        assertFalse(items[1].publishedTimeIsApproxHint)
    }

    @Test
    fun `parses beduin titleLabelGrid card and url slug fallback`() {
        val html = """
            <html><body>
              <div data-marker="item">
                <a href="/krasnodar/telefony/iphone_15_pro_256_gb_8642398686"></a>
                <div data-marker="mainSpreadContainer/leftChildren">
                  <div data-marker="titleLabelGrid"><span>iPhone 15 Pro, 256 ГБ</span></div>
                </div>
                <span data-marker="item-price">49 990 ₽</span>
              </div>
              <div data-marker="item">
                <a href="/krasnodar/telefony/samsung_galaxy_s24_8642398687"></a>
                <span data-marker="item-price">41 000 ₽</span>
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodar/telefony")
        assertEquals(2, items.size)
        assertEquals("iPhone 15 Pro, 256 ГБ", items[0].title)
        assertEquals("Samsung galaxy s24", items[1].title)
    }

    @Test
    fun `filters out listings from other cities when searching Krasnodar`() {
        val html = """
            <html><body>
              <div data-marker="item" data-item-id="9000000001">
                <a data-marker="item-title" href="/krasnodar/telefony/iphone_15_pro_9000000001">iPhone 15 Pro Краснодар</a>
                <span data-marker="item-price">39 990 ₽</span>
              </div>
              <div data-marker="item" data-item-id="9000000002">
                <a data-marker="item-title" href="/penza/telefony/iphone_15_plus_9000000002">iPhone 15 Plus Пенза</a>
                <span data-marker="item-price">39 990 ₽</span>
              </div>
            </body></html>
        """.trimIndent()
        val items = parser.parseSearchResults(html, "https://www.avito.ru/krasnodarskiy_kray/telefony")
        assertEquals(1, items.size)
        assertEquals("9000000001", items.first().avitoItemId)
    }
}
