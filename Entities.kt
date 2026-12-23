package com.avitohunter.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.ReplyHistoryRecord
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.domain.model.SearchTask
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val entityJson = Json { ignoreUnknownKeys = true }

@Entity(tableName = "search_tasks")
data class SearchTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val numericRulesJson: String = "[]",
    val targetPriceRub: Int? = null,
    val minPriceRub: Int? = null,
    val maxPriceRub: Int? = null,
    val isInitializedBaseline: Boolean = false,
    val lastCheckedAtMillis: Long? = null,
    val lastListingFoundAtMillis: Long? = null,
    val lastListingPublishedAtMillis: Long? = null,
    val lastErrorText: String? = null,
    val hasUnreadNew: Boolean = false,
    val totalFoundCount: Int = 0,
    val unreadNewCount: Int = 0,
    val isDeleted: Boolean = false
)

@Entity(
    tableName = "found_listings",
    indices = [
        Index(value = ["avitoItemId"]),
        Index(value = ["sellerCanonicalKey"]),
        Index(value = ["isHidden", "foundAtMillis"])
    ]
)
data class FoundListingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val avitoItemId: String = "",
    val title: String,
    val priceRub: Int,
    val batteryPercent: Int? = null,
    val sellerName: String,
    val sellerRating: Double? = null,
    val sellerReviewsCount: Int? = null,
    val sellerUrl: String,
    val sellerCanonicalKey: String,
    val listingUrl: String,
    val foundAtMillis: Long = System.currentTimeMillis(),
    val publishedAtMillis: Long? = null,
    val publishedTimeIsApprox: Boolean = false,
    val isHidden: Boolean = false,
    val replyStatus: String = ReplyStatus.NOT_REPLIED.name,
    val lastReplyText: String? = null,
    val lastRepliedAtMillis: Long? = null,
    val matchedAttributeBadge: String? = null,
    val imageUrl: String? = null,
    val isBlacklistedSeller: Boolean = false,
    val isTopPrice: Boolean = false,
    val isViewed: Boolean = false
)

@Entity(
    tableName = "seen_listings",
    primaryKeys = ["taskId", "avitoItemId"],
    indices = [Index(value = ["firstSeenAtMillis"])]
)
data class SeenListingEntity(
    val taskId: Long = 0L,
    val avitoItemId: String,
    val firstSeenAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "blacklisted_sellers")
data class BlacklistedSellerEntity(
    @PrimaryKey val canonicalKey: String,
    val originalUrl: String,
    val note: String = "",
    val sellerRating: Double? = null,
    val sellerReviewsCount: Int? = null,
    val addedAtMillis: Long = System.currentTimeMillis(),
    val isEnabled: Boolean = true,
    val isDeleted: Boolean = false
)

@Entity(tableName = "message_templates")
data class MessageTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val body: String,
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false
)

@Entity(
    tableName = "reply_history",
    indices = [
        Index(value = ["sellerCanonicalKey", "repliedAtMillis"]),
        Index(value = ["repliedAtMillis"])
    ]
)
data class ReplyHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val listingId: Long,
    val avitoItemId: String,
    val sellerCanonicalKey: String,
    val status: String,
    val usedText: String,
    val repliedAtMillis: Long = System.currentTimeMillis()
)

fun SearchTaskEntity.toDomain() = SearchTask(
    id = id,
    name = name,
    url = url,
    isEnabled = isEnabled,
    numericRules = runCatching {
        entityJson.decodeFromString<List<NumericRangeRule>>(numericRulesJson)
    }.getOrDefault(emptyList()),
    targetPriceRub = targetPriceRub,
    minPriceRub = minPriceRub,
    maxPriceRub = maxPriceRub,
    isInitializedBaseline = isInitializedBaseline,
    lastCheckedAtMillis = lastCheckedAtMillis,
    lastListingFoundAtMillis = lastListingFoundAtMillis,
    lastListingPublishedAtMillis = lastListingPublishedAtMillis,
    lastErrorText = lastErrorText,
    hasUnreadNew = hasUnreadNew,
    totalFoundCount = totalFoundCount,
    unreadNewCount = unreadNewCount,
    isDeleted = isDeleted,
    createdAtMillis = createdAtMillis
)

fun SearchTask.toEntity() = SearchTaskEntity(
    id = id,
    name = name,
    url = url,
    isEnabled = isEnabled,
    createdAtMillis = createdAtMillis,
    numericRulesJson = entityJson.encodeToString(numericRules),
    targetPriceRub = targetPriceRub,
    minPriceRub = minPriceRub,
    maxPriceRub = maxPriceRub,
    isInitializedBaseline = isInitializedBaseline,
    lastCheckedAtMillis = lastCheckedAtMillis,
    lastListingFoundAtMillis = lastListingFoundAtMillis,
    lastListingPublishedAtMillis = lastListingPublishedAtMillis,
    lastErrorText = lastErrorText,
    hasUnreadNew = hasUnreadNew,
    totalFoundCount = totalFoundCount,
    unreadNewCount = unreadNewCount,
    isDeleted = isDeleted
)

fun FoundListingEntity.toDomain() = FoundListing(
    id = id,
    taskId = taskId,
    avitoItemId = avitoItemId,
    title = title,
    priceRub = priceRub,
    batteryPercent = batteryPercent,
    matchedAttributeBadge = matchedAttributeBadge,
    imageUrl = imageUrl,
    sellerName = sellerName,
    sellerRating = sellerRating,
    sellerReviewsCount = sellerReviewsCount,
    sellerUrl = sellerUrl,
    sellerCanonicalKey = sellerCanonicalKey,
    listingUrl = listingUrl,
    foundAtMillis = foundAtMillis,
    publishedAtMillis = publishedAtMillis,
    publishedTimeIsApprox = publishedTimeIsApprox,
    isHidden = isHidden,
    isBlacklistedSeller = isBlacklistedSeller,
    isTopPrice = isTopPrice,
    isViewed = isViewed,
    replyStatus = runCatching { ReplyStatus.valueOf(replyStatus) }.getOrDefault(ReplyStatus.NOT_REPLIED),
    lastReplyText = lastReplyText,
    lastRepliedAtMillis = lastRepliedAtMillis
)

fun FoundListing.toEntity() = FoundListingEntity(
    id = id,
    taskId = taskId,
    avitoItemId = avitoItemId,
    title = title,
    priceRub = priceRub,
    batteryPercent = batteryPercent,
    sellerName = sellerName,
    sellerRating = sellerRating,
    sellerReviewsCount = sellerReviewsCount,
    sellerUrl = sellerUrl,
    sellerCanonicalKey = sellerCanonicalKey,
    listingUrl = listingUrl,
    foundAtMillis = foundAtMillis,
    publishedAtMillis = publishedAtMillis,
    publishedTimeIsApprox = publishedTimeIsApprox,
    isHidden = isHidden,
    replyStatus = replyStatus.name,
    lastReplyText = lastReplyText,
    lastRepliedAtMillis = lastRepliedAtMillis,
    matchedAttributeBadge = matchedAttributeBadge,
    imageUrl = imageUrl,
    isBlacklistedSeller = isBlacklistedSeller,
    isTopPrice = isTopPrice,
    isViewed = isViewed
)

fun BlacklistedSellerEntity.toDomain() = BlacklistedSeller(
    canonicalKey = canonicalKey,
    originalUrl = originalUrl,
    note = note,
    sellerRating = sellerRating,
    sellerReviewsCount = sellerReviewsCount,
    isEnabled = isEnabled,
    isDeleted = isDeleted,
    addedAtMillis = addedAtMillis
)

fun BlacklistedSeller.toEntity() = BlacklistedSellerEntity(
    canonicalKey = canonicalKey,
    originalUrl = originalUrl,
    note = note,
    sellerRating = sellerRating,
    sellerReviewsCount = sellerReviewsCount,
    addedAtMillis = addedAtMillis,
    isEnabled = isEnabled,
    isDeleted = isDeleted
)

fun MessageTemplateEntity.toDomain() = MessageTemplate(
    id = id,
    title = title,
    body = body,
    isEnabled = isEnabled,
    isDeleted = isDeleted,
    createdAtMillis = createdAtMillis
)

fun MessageTemplate.toEntity() = MessageTemplateEntity(
    id = id,
    title = title,
    body = body,
    isEnabled = isEnabled,
    createdAtMillis = createdAtMillis,
    isDeleted = isDeleted
)

fun ReplyHistoryEntity.toDomain() = ReplyHistoryRecord(
    id = id,
    listingId = listingId,
    avitoItemId = avitoItemId,
    sellerCanonicalKey = sellerCanonicalKey,
    status = runCatching { ReplyStatus.valueOf(status) }.getOrDefault(ReplyStatus.NOT_REPLIED),
    usedText = usedText,
    repliedAtMillis = repliedAtMillis
)

fun ReplyHistoryRecord.toEntity() = ReplyHistoryEntity(
    id = id,
    listingId = listingId,
    avitoItemId = avitoItemId,
    sellerCanonicalKey = sellerCanonicalKey,
    status = status.name,
    usedText = usedText,
    repliedAtMillis = repliedAtMillis
)
