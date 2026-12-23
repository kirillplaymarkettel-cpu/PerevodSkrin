package com.avitohunter.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchTaskDao {
    @Query("SELECT * FROM search_tasks WHERE isDeleted = 0 ORDER BY createdAtMillis DESC")
    fun observeActive(): Flow<List<SearchTaskEntity>>

    @Query("SELECT * FROM search_tasks WHERE isDeleted = 1 ORDER BY createdAtMillis DESC")
    fun observeTrashed(): Flow<List<SearchTaskEntity>>

    @Query("SELECT * FROM search_tasks WHERE isDeleted = 0 ORDER BY createdAtMillis DESC")
    suspend fun getAllActive(): List<SearchTaskEntity>

    @Query("SELECT * FROM search_tasks WHERE isDeleted = 0 AND isEnabled = 1 ORDER BY createdAtMillis ASC")
    suspend fun getEnabled(): List<SearchTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SearchTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<SearchTaskEntity>)

    @Update
    suspend fun update(entity: SearchTaskEntity)

    @Query("UPDATE search_tasks SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE search_tasks SET isInitializedBaseline = :initialized WHERE id = :id")
    suspend fun setBaselineInitialized(id: Long, initialized: Boolean)

    @Query("UPDATE search_tasks SET lastCheckedAtMillis = :checkedAtMillis, lastErrorText = :errorText WHERE id = :id")
    suspend fun updateCheckStatus(id: Long, checkedAtMillis: Long, errorText: String?)

    @Query("UPDATE search_tasks SET lastListingFoundAtMillis = :foundAtMillis, lastListingPublishedAtMillis = :publishedAtMillis WHERE id = :id")
    suspend fun updateLastListingTimes(id: Long, foundAtMillis: Long, publishedAtMillis: Long?)

    @Query("UPDATE search_tasks SET hasUnreadNew = :hasUnread WHERE id = :id")
    suspend fun setHasUnreadNew(id: Long, hasUnread: Boolean)

    @Query("UPDATE search_tasks SET totalFoundCount = totalFoundCount + 1, unreadNewCount = unreadNewCount + 1, hasUnreadNew = 1 WHERE id = :id")
    suspend fun incrementFoundCounters(id: Long)

    @Query("UPDATE search_tasks SET hasUnreadNew = 0, unreadNewCount = 0 WHERE id = :id")
    suspend fun markTaskRead(id: Long)

    @Query("UPDATE search_tasks SET hasUnreadNew = 0, unreadNewCount = 0")
    suspend fun clearAllUnreadNew()

    @Query("UPDATE search_tasks SET hasUnreadNew = 0, unreadNewCount = 0, totalFoundCount = 0")
    suspend fun resetAllCountersOnFeedClear()

    @Query("SELECT COALESCE(SUM(unreadNewCount), 0) FROM search_tasks WHERE isDeleted = 0")
    suspend fun getTotalUnreadCount(): Int

    @Query("UPDATE search_tasks SET isDeleted = :deleted WHERE id = :id")
    suspend fun setDeleted(id: Long, deleted: Boolean)

    @Query("DELETE FROM search_tasks WHERE id = :id")
    suspend fun hardDeleteById(id: Long)

    @Query("DELETE FROM search_tasks WHERE isDeleted = 1")
    suspend fun emptyTrash()

    @Query("DELETE FROM search_tasks")
    suspend fun clearAll()
}

@Dao
interface FoundListingDao {
    @Query("SELECT * FROM found_listings WHERE isHidden = 0 ORDER BY foundAtMillis DESC LIMIT 500")
    fun observeVisible(): Flow<List<FoundListingEntity>>

    @Query("SELECT * FROM found_listings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FoundListingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FoundListingEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<FoundListingEntity>)

    @Query("UPDATE found_listings SET isHidden = 1 WHERE id = :id")
    suspend fun hideById(id: Long)

    @Query("UPDATE found_listings SET isHidden = 0 WHERE id = :id")
    suspend fun unhideById(id: Long)

    @Query("UPDATE found_listings SET isViewed = 1 WHERE id = :id")
    suspend fun markViewed(id: Long)

    @Query(
        """
        UPDATE found_listings
        SET sellerName = :sellerName,
            sellerUrl = :sellerUrl,
            sellerCanonicalKey = :canonicalKey,
            sellerRating = COALESCE(:sellerRating, sellerRating),
            sellerReviewsCount = COALESCE(:sellerReviewsCount, sellerReviewsCount)
        WHERE id = :listingId
        """
    )
    suspend fun updateSellerInfo(
        listingId: Long,
        sellerName: String,
        sellerUrl: String,
        canonicalKey: String,
        sellerRating: Double?,
        sellerReviewsCount: Int?
    )

    @Query("UPDATE found_listings SET isBlacklistedSeller = :blacklisted WHERE id = :listingId")
    suspend fun setBlacklistedFlagById(listingId: Long, blacklisted: Boolean)

    @Query("UPDATE found_listings SET isBlacklistedSeller = 1 WHERE id IN (:listingIds)")
    suspend fun markBlacklistedByIds(listingIds: List<Long>)

    @Query(
        """
        UPDATE found_listings
        SET sellerCanonicalKey = CASE WHEN sellerCanonicalKey = '' THEN :canonicalKey ELSE sellerCanonicalKey END,
            isBlacklistedSeller = 1
        WHERE id = :listingId
        """
    )
    suspend fun markBlacklistedPreservingSellerById(listingId: Long, canonicalKey: String)

    @Query(
        """
        UPDATE found_listings
        SET sellerName = CASE WHEN :sellerName != '' THEN :sellerName ELSE sellerName END,
            sellerUrl = CASE WHEN :sellerUrl != '' THEN :sellerUrl ELSE sellerUrl END,
            sellerCanonicalKey = :canonicalKey,
            isBlacklistedSeller = 1
        WHERE id = :listingId
        """
    )
    suspend fun markBlacklistedById(
        listingId: Long,
        sellerName: String,
        sellerUrl: String,
        canonicalKey: String
    )

    @Query(
        """
        UPDATE found_listings
        SET sellerName = CASE WHEN :sellerName != '' THEN :sellerName ELSE sellerName END,
            sellerUrl = CASE WHEN :sellerUrl != '' THEN :sellerUrl ELSE sellerUrl END,
            sellerCanonicalKey = :canonicalKey,
            isBlacklistedSeller = 1
        WHERE avitoItemId = :avitoItemId
        """
    )
    suspend fun markBlacklistedByAvitoItemId(
        avitoItemId: String,
        sellerName: String,
        sellerUrl: String,
        canonicalKey: String
    )

    @Query("UPDATE found_listings SET isBlacklistedSeller = :blacklisted WHERE sellerCanonicalKey = :canonicalKey")
    suspend fun setBlacklistedFlagBySeller(canonicalKey: String, blacklisted: Boolean)

    @Query(
        """
        UPDATE found_listings
        SET replyStatus = :status,
            lastReplyText = :usedText,
            lastRepliedAtMillis = :repliedAtMillis
        WHERE id = :listingId
        """
    )
    suspend fun updateReplyStatus(
        listingId: Long,
        status: String,
        usedText: String,
        repliedAtMillis: Long
    )

    @Query(
        """
        DELETE FROM found_listings
        WHERE isHidden = 0
          AND taskId = :taskId
          AND id NOT IN (
              SELECT id FROM found_listings
              WHERE isHidden = 0 AND taskId = :taskId
              ORDER BY foundAtMillis DESC
              LIMIT :limit
          )
        """
    )
    suspend fun trimVisibleForTask(taskId: Long, limit: Int)

    @Query("SELECT DISTINCT taskId FROM found_listings WHERE isHidden = 0")
    suspend fun getVisibleTaskIds(): List<Long>

    @Query("SELECT * FROM found_listings WHERE isBlacklistedSeller = 1 AND sellerRating IS NOT NULL AND sellerReviewsCount >= 15")
    suspend fun getBlacklistedLargeShopListings(): List<FoundListingEntity>

    @Query("DELETE FROM found_listings")
    suspend fun clearAll()
}

@Dao
interface SeenListingDao {
    @Query("SELECT avitoItemId FROM seen_listings WHERE taskId = :taskId")
    suspend fun getIdsForTask(taskId: Long): List<String>

    @Query("SELECT COUNT(*) FROM seen_listings")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: SeenListingEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<SeenListingEntity>)

    @Query("DELETE FROM seen_listings WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: Long)

    @Query("DELETE FROM seen_listings WHERE taskId IN (SELECT id FROM search_tasks WHERE isDeleted = 1)")
    suspend fun deleteForTrashedTasks()

    @Query("DELETE FROM seen_listings")
    suspend fun clearAll()

    @Query("DELETE FROM seen_listings WHERE firstSeenAtMillis < :olderThanMillis")
    suspend fun pruneOlderThan(olderThanMillis: Long)
}

@Dao
interface BlacklistDao {
    @Query("SELECT * FROM blacklisted_sellers WHERE isDeleted = 0 ORDER BY addedAtMillis DESC")
    fun observeActive(): Flow<List<BlacklistedSellerEntity>>

    @Query("SELECT * FROM blacklisted_sellers WHERE isDeleted = 1 ORDER BY addedAtMillis DESC")
    fun observeTrashed(): Flow<List<BlacklistedSellerEntity>>

    @Query("SELECT * FROM blacklisted_sellers WHERE isDeleted = 0 ORDER BY addedAtMillis DESC")
    suspend fun getAllActive(): List<BlacklistedSellerEntity>

    @Query("SELECT * FROM blacklisted_sellers WHERE isDeleted = 0 AND isEnabled = 1")
    suspend fun getAllEnabled(): List<BlacklistedSellerEntity>

    @Query("SELECT canonicalKey FROM blacklisted_sellers WHERE isDeleted = 0 AND isEnabled = 1")
    suspend fun getEnabledCanonicalKeys(): List<String>

    @Query("SELECT canonicalKey FROM blacklisted_sellers WHERE isDeleted = 0")
    suspend fun getAllActiveCanonicalKeys(): List<String>

    @Query("SELECT COUNT(*) > 0 FROM blacklisted_sellers WHERE canonicalKey = :canonicalKey AND isDeleted = 0")
    suspend fun isPresentAndNotDeleted(canonicalKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BlacklistedSellerEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<BlacklistedSellerEntity>): List<Long>

    @Query("UPDATE blacklisted_sellers SET isEnabled = :enabled WHERE canonicalKey = :canonicalKey")
    suspend fun setEnabled(canonicalKey: String, enabled: Boolean)

    @Query("UPDATE blacklisted_sellers SET isDeleted = :deleted WHERE canonicalKey = :canonicalKey")
    suspend fun setDeleted(canonicalKey: String, deleted: Boolean)

    @Query("UPDATE blacklisted_sellers SET isDeleted = 1 WHERE isDeleted = 0")
    suspend fun softClearAll()

    @Query("DELETE FROM blacklisted_sellers WHERE canonicalKey = :canonicalKey")
    suspend fun hardDeleteByKey(canonicalKey: String)

    @Query("DELETE FROM blacklisted_sellers WHERE isDeleted = 1")
    suspend fun emptyTrash()

    @Query("DELETE FROM blacklisted_sellers")
    suspend fun clearAll()
}

@Dao
interface MessageTemplateDao {
    @Query("SELECT * FROM message_templates WHERE isDeleted = 0 ORDER BY id ASC")
    fun observeActive(): Flow<List<MessageTemplateEntity>>

    @Query("SELECT * FROM message_templates WHERE isDeleted = 1 ORDER BY id ASC")
    fun observeTrashed(): Flow<List<MessageTemplateEntity>>

    @Query("SELECT * FROM message_templates WHERE isDeleted = 0 ORDER BY id ASC")
    suspend fun getAllActive(): List<MessageTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MessageTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<MessageTemplateEntity>)

    @Update
    suspend fun update(entity: MessageTemplateEntity)

    @Query("UPDATE message_templates SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE message_templates SET isDeleted = :deleted WHERE id = :id")
    suspend fun setDeleted(id: Long, deleted: Boolean)

    @Query("DELETE FROM message_templates WHERE id = :id")
    suspend fun hardDeleteById(id: Long)

    @Query("DELETE FROM message_templates WHERE isDeleted = 1")
    suspend fun emptyTrash()

    @Query("DELETE FROM message_templates")
    suspend fun clearAll()
}

@Dao
interface ReplyHistoryDao {
    @Query("SELECT * FROM reply_history WHERE repliedAtMillis >= :sinceMillis ORDER BY repliedAtMillis DESC")
    suspend fun getSince(sinceMillis: Long): List<ReplyHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReplyHistoryEntity): Long

    @Query("DELETE FROM reply_history WHERE repliedAtMillis < :olderThanMillis")
    suspend fun pruneOlderThan(olderThanMillis: Long)
}
