package com.avitohunter.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SearchTaskEntity::class,
        FoundListingEntity::class,
        SeenListingEntity::class,
        BlacklistedSellerEntity::class,
        MessageTemplateEntity::class,
        ReplyHistoryEntity::class
    ],
    version = 10,
    exportSchema = true
)
abstract class AvitoHunterDatabase : RoomDatabase() {

    abstract fun searchTaskDao(): SearchTaskDao
    abstract fun foundListingDao(): FoundListingDao
    abstract fun seenListingDao(): SeenListingDao
    abstract fun blacklistDao(): BlacklistDao
    abstract fun messageTemplateDao(): MessageTemplateDao
    abstract fun replyHistoryDao(): ReplyHistoryDao

    companion object {
        private const val DB_NAME = "avitohunter.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE found_listings ADD COLUMN avitoItemId TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_found_listings_avitoItemId ON found_listings(avitoItemId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS seen_listings (
                        avitoItemId TEXT NOT NULL PRIMARY KEY,
                        firstSeenAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE found_listings ADD COLUMN replyStatus TEXT NOT NULL DEFAULT 'NOT_REPLIED'")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN lastReplyText TEXT")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN lastRepliedAtMillis INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reply_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        listingId INTEGER NOT NULL,
                        avitoItemId TEXT NOT NULL,
                        sellerCanonicalKey TEXT NOT NULL,
                        status TEXT NOT NULL,
                        usedText TEXT NOT NULL,
                        repliedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_reply_history_sellerCanonicalKey_repliedAtMillis ON reply_history(sellerCanonicalKey, repliedAtMillis)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_reply_history_repliedAtMillis ON reply_history(repliedAtMillis)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN numericRulesJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN targetPriceRub INTEGER")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN isInitializedBaseline INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE found_listings ADD COLUMN matchedAttributeBadge TEXT")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN imageUrl TEXT")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN isBlacklistedSeller INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN isTopPrice INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN isViewed INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE blacklisted_sellers ADD COLUMN isEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE blacklisted_sellers ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE message_templates ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN minPriceRub INTEGER")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN maxPriceRub INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN lastCheckedAtMillis INTEGER")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN lastListingFoundAtMillis INTEGER")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN lastListingPublishedAtMillis INTEGER")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN lastErrorText TEXT")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN sellerReviewsCount INTEGER")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN publishedAtMillis INTEGER")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN hasUnreadNew INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN totalFoundCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE search_tasks ADD COLUMN unreadNewCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE found_listings ADD COLUMN publishedTimeIsApprox INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE search_tasks
                    SET totalFoundCount = (
                        SELECT COUNT(*)
                        FROM found_listings
                        WHERE found_listings.taskId = search_tasks.id
                          AND found_listings.isBlacklistedSeller = 0
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS seen_listings_new (
                        taskId INTEGER NOT NULL,
                        avitoItemId TEXT NOT NULL,
                        firstSeenAtMillis INTEGER NOT NULL,
                        PRIMARY KEY(taskId, avitoItemId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO seen_listings_new (taskId, avitoItemId, firstSeenAtMillis)
                    SELECT t.id, s.avitoItemId, s.firstSeenAtMillis
                    FROM seen_listings s
                    CROSS JOIN search_tasks t
                    WHERE t.isDeleted = 0
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO seen_listings_new (taskId, avitoItemId, firstSeenAtMillis)
                    SELECT f.taskId, s.avitoItemId, s.firstSeenAtMillis
                    FROM seen_listings s
                    INNER JOIN found_listings f ON f.avitoItemId = s.avitoItemId
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE seen_listings")
                db.execSQL("ALTER TABLE seen_listings_new RENAME TO seen_listings")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_seen_listings_firstSeenAtMillis ON seen_listings(firstSeenAtMillis)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE blacklisted_sellers ADD COLUMN sellerRating REAL")
                db.execSQL("ALTER TABLE blacklisted_sellers ADD COLUMN sellerReviewsCount INTEGER")
                db.execSQL(
                    """
                    UPDATE blacklisted_sellers
                    SET sellerRating = (
                        SELECT f.sellerRating
                        FROM found_listings f
                        WHERE f.sellerCanonicalKey = blacklisted_sellers.canonicalKey
                          AND f.sellerRating IS NOT NULL
                        ORDER BY f.foundAtMillis DESC
                        LIMIT 1
                    ),
                    sellerReviewsCount = (
                        SELECT f.sellerReviewsCount
                        FROM found_listings f
                        WHERE f.sellerCanonicalKey = blacklisted_sellers.canonicalKey
                          AND f.sellerReviewsCount IS NOT NULL
                        ORDER BY f.foundAtMillis DESC
                        LIMIT 1
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): AvitoHunterDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AvitoHunterDatabase::class.java,
                DB_NAME
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10
                )
                .addCallback(PrepopulateCallback())
                .build()
        }
    }

    private class PrepopulateCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            val now = System.currentTimeMillis()
            val defaults = listOf(
                Triple(
                    "Короткий вопрос",
                    "Здравствуйте! Объявление ещё актуально? Когда удобно посмотреть?",
                    now
                ),
                Triple(
                    "Уточнение состояния",
                    "Добрый день! Подскажите, пожалуйста, без скрытых нюансов и ремонтов? Готов забрать сегодня.",
                    now + 1
                ),
                Triple(
                    "Где забрать",
                    "Здравствуйте! Интересует ваш вариант. Где территориально находитесь?",
                    now + 2
                )
            )
            defaults.forEach { (title, body, ts) ->
                db.execSQL(
                    "INSERT INTO message_templates (title, body, isEnabled, createdAtMillis, isDeleted) VALUES (?, ?, 1, ?, 0)",
                    arrayOf<Any>(title, body, ts)
                )
            }
        }
    }
}
