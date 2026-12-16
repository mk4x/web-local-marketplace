@file:Suppress("MatchingDeclarationName")

package com.g7.recommendation

import com.g7.database.jooq.enums.ListingInteractionType
import com.g7.database.jooq.enums.ListingKind
import com.g7.db.types.CategoryPath
import java.math.BigDecimal
import java.util.UUID

data class ListingInteraction(
    val userId: UUID? = null,
    val type: ListingInteractionType,
    val listingId: UUID? = null,
    val text: String? = null,
    val category: CategoryPath? = null,
    val kind: ListingKind? = null,
    val minPrice: BigDecimal? = null,
    val maxPrice: BigDecimal? = null,
)
