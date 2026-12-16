@file:Suppress("TooManyFunctions")

package com.g7.listing

import com.g7.database.jooq.enums.DeliveryOption
import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.db.types.CategoryPath
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class NewListing(
    val sellerId: UUID,
    val title: String,
    val category: CategoryPath,
    val lon: Double,
    val lat: Double,
    val city: String,
    val price: BigDecimal? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val imageUrls: List<String> = emptyList(),
    val kind: ListingKind = ListingKind.sale,
    val condition: ListingCondition? = null,
    val negotiable: Boolean = false,
    val quantity: Int = 1,
    val delivery: List<DeliveryOption> = listOf(DeliveryOption.pickup),
    val postalCode: String? = null,
    val country: String = "dk",
    val visibleDays: Int = 30,
    val id: UUID = UUID.randomUUID(),
    val currency: String = "dkk",
)

data class ListingEdit(
    val listingId: UUID,
    val sellerId: UUID,
    val expectedVersion: Long,
    val reason: String,
    val title: String? = null,
    val description: String? = null,
    val price: BigDecimal? = null,
    val kind: ListingKind? = null,
    val category: CategoryPath? = null,
    val tags: List<String>? = null,
    val imageUrls: List<String>? = null,
    val lon: Double? = null,
    val lat: Double? = null,
    val quantity: Int? = null,
    val negotiable: Boolean? = null,
    val condition: ListingCondition? = null,
    val delivery: List<DeliveryOption>? = null,
    val status: ListingStatus? = null,
    val clearPrice: Boolean = false,
    val clearCondition: Boolean = false,
)

data class SearchFilter(
    val lon: Double,
    val lat: Double,
    val text: String? = null,
    val category: CategoryPath? = null,
    val kind: ListingKind? = null,
    val categories: List<CategoryPath> = emptyList(),
    val kinds: List<ListingKind> = emptyList(),
    val minPrice: BigDecimal? = null,
    val maxPrice: BigDecimal? = null,
    val sort: String = "relevance",
    val radiusM: Int? = null,
    val limit: Int = 30,
    val offset: Int = 0,
)

data class SellerListingsFilter(
    val sellerId: UUID,
    val limit: Int = 30,
    val offset: Int = 0,
)

data class Listing(
    val id: UUID,
    val sellerId: UUID,
    val sellerName: String,
    val version: Long,
    val updatedAt: OffsetDateTime,
    val title: String,
    val description: String,
    val category: CategoryPath,
    val tags: List<String>,
    val imageUrls: List<String>,
    val kind: ListingKind,
    val status: ListingStatus,
    val condition: ListingCondition?,
    val price: BigDecimal?,
    val currency: String?,
    val negotiable: Boolean,
    val quantity: Int,
    val delivery: List<String>,
    val lon: Double?,
    val lat: Double?,
)

data class ListingHit(
    val id: UUID,
    val title: String,
    val kind: ListingKind,
    val price: BigDecimal?,
    val currency: String?,
    val thumbnail: String?,
    val distanceM: Double,
)

data class ListingRevision(
    val version: Long,
    val createdAt: OffsetDateTime,
    val reason: String?,
    val status: ListingStatus,
    val title: String,
    val price: BigDecimal?,
)
