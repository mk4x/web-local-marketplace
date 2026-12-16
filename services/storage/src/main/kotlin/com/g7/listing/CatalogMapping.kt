package com.g7.listing

import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.db.types.CategoryPath
import com.g7.recommendation.ListingInteraction
import com.g7.recommendations.v1.RecordInteractionRequest
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import com.g7.catalog.v1.Listing as ListingMessage
import com.g7.catalog.v1.ListingHit as ListingHitMessage
import com.g7.catalog.v1.ListingRevision as ListingRevisionMessage

fun ListingMessage.toListing(): Listing {
    var condition: ListingCondition? = null
    if (hasCondition()) {
        condition = ListingCondition.lookupLiteral(this.condition)
    }
    var price: BigDecimal? = null
    if (hasPrice()) {
        price = BigDecimal(this.price)
    }
    var currency: String? = null
    if (hasCurrency()) {
        currency = this.currency
    }
    var lon: Double? = null
    if (hasLon()) {
        lon = this.lon
    }
    var lat: Double? = null
    if (hasLat()) {
        lat = this.lat
    }
    val updatedAt =
        OffsetDateTime.ofInstant(
            Instant.ofEpochSecond(updatedAt.seconds, updatedAt.nanos.toLong()),
            ZoneOffset.UTC,
        )
    return Listing(
        id = UUID.fromString(id),
        sellerId = UUID.fromString(sellerId),
        sellerName = sellerName,
        version = version,
        updatedAt = updatedAt,
        title = title,
        description = description,
        category = CategoryPath.parse(category),
        tags = tagsList,
        imageUrls = imageUrlsList,
        kind = ListingKind.lookupLiteral(kind),
        status = ListingStatus.lookupLiteral(status),
        condition = condition,
        price = price,
        currency = currency,
        negotiable = negotiable,
        quantity = quantity,
        delivery = deliveryList,
        lon = lon,
        lat = lat,
    )
}

fun ListingHitMessage.toListingHit(): ListingHit {
    var price: BigDecimal? = null
    if (hasPrice()) {
        price = BigDecimal(this.price)
    }
    var currency: String? = null
    if (hasCurrency()) {
        currency = this.currency
    }
    var thumbnail: String? = null
    if (hasThumbnail()) {
        thumbnail = this.thumbnail
    }
    return ListingHit(
        id = UUID.fromString(id),
        title = title,
        kind = ListingKind.lookupLiteral(kind),
        price = price,
        currency = currency,
        thumbnail = thumbnail,
        distanceM = distanceM,
    )
}

fun ListingRevisionMessage.toListingRevision(): ListingRevision {
    var reason: String? = null
    if (hasReason()) {
        reason = this.reason
    }
    var price: BigDecimal? = null
    if (hasPrice()) {
        price = BigDecimal(this.price)
    }
    val createdAt =
        OffsetDateTime.ofInstant(
            Instant.ofEpochSecond(createdAt.seconds, createdAt.nanos.toLong()),
            ZoneOffset.UTC,
        )
    return ListingRevision(
        version = version,
        createdAt = createdAt,
        reason = reason,
        status = ListingStatus.lookupLiteral(status),
        title = title,
        price = price,
    )
}

fun ListingInteraction.toRecordRequest(): RecordInteractionRequest {
    val request =
        RecordInteractionRequest
            .newBuilder()
            .setUserId(userId.toString())
            .setType(type.literal)
    if (listingId != null) {
        request.setListingId(listingId.toString())
    }
    if (text != null) {
        request.setText(text)
    }
    if (category != null) {
        request.setCategory(category.toString())
    }
    if (kind != null) {
        request.setKind(kind.literal)
    }
    if (minPrice != null) {
        request.setMinPrice(minPrice.toPlainString())
    }
    if (maxPrice != null) {
        request.setMaxPrice(maxPrice.toPlainString())
    }
    return request.build()
}

fun OffsetDateTime.toTimestamp(): com.google.protobuf.Timestamp =
    com.google.protobuf.Timestamp
        .newBuilder()
        .setSeconds(
            toEpochSecond(),
        ).setNanos(nano)
        .build()

fun Listing.toProto(): ListingMessage =
    ListingMessage
        .newBuilder()
        .setId(id.toString())
        .setSellerId(sellerId.toString())
        .setSellerName(sellerName)
        .setVersion(version)
        .setUpdatedAt(updatedAt.toTimestamp())
        .setTitle(title)
        .setDescription(description)
        .setCategory(category.toString())
        .addAllTags(tags)
        .addAllImageUrls(imageUrls)
        .setKind(kind.literal)
        .setStatus(status.literal)
        .setNegotiable(negotiable)
        .setQuantity(quantity)
        .addAllDelivery(delivery)
        .apply {
            this@toProto.condition?.let { setCondition(it.literal) }
            this@toProto.price?.let { setPrice(it.toPlainString()) }
            this@toProto.currency?.let(::setCurrency)
            this@toProto.lon?.let(::setLon)
            this@toProto.lat?.let(::setLat)
        }.build()

fun ListingHit.toProto(): ListingHitMessage =
    ListingHitMessage
        .newBuilder()
        .setId(id.toString())
        .setTitle(title)
        .setKind(kind.literal)
        .setDistanceM(distanceM)
        .apply {
            this@toProto.price?.let { setPrice(it.toPlainString()) }
            this@toProto.currency?.let(::setCurrency)
            this@toProto.thumbnail?.let(::setThumbnail)
        }.build()

fun ListingRevision.toProto(): ListingRevisionMessage =
    ListingRevisionMessage
        .newBuilder()
        .setVersion(version)
        .setCreatedAt(createdAt.toTimestamp())
        .setStatus(status.literal)
        .setTitle(title)
        .apply {
            this@toProto.reason?.let(::setReason)
            this@toProto.price?.let { setPrice(it.toPlainString()) }
        }.build()
