package com.g7.listing

import com.g7.catalog.v1.CreateListingRequest
import com.g7.catalog.v1.EditListingRequest
import com.g7.catalog.v1.SearchListingsRequest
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

fun NewListing.toCreateRequest(): CreateListingRequest {
    val request =
        CreateListingRequest
            .newBuilder()
            .setSellerId(sellerId.toString())
            .setTitle(title)
            .setCategory(category.toString())
            .setLon(lon)
            .setLat(lat)
            .setCity(city)
            .setCurrency(currency)
            .setDescription(description)
            .addAllTags(tags)
            .addAllImageUrls(imageUrls)
            .setKind(kind.literal)
            .setNegotiable(negotiable)
            .setQuantity(quantity)
            .addAllDelivery(delivery.map { it.literal })
            .setCountry(country)
            .setVisibleDays(visibleDays)
    if (price != null) {
        request.setPrice(price.toPlainString())
    }
    if (condition != null) {
        request.setCondition(condition.literal)
    }
    if (postalCode != null) {
        request.setPostalCode(postalCode)
    }
    return request.build()
}

fun ListingEdit.toEditRequest(): EditListingRequest {
    val request =
        EditListingRequest
            .newBuilder()
            .setListingId(listingId.toString())
            .setSellerId(sellerId.toString())
            .setExpectedVersion(expectedVersion)
            .setReason(reason)
    if (title != null) {
        request.setTitle(title)
    }
    if (description != null) {
        request.setDescription(description)
    }
    if (price != null) {
        request.setPrice(price.toPlainString())
    }
    if (kind != null) {
        request.setKind(kind.literal)
    }
    if (category != null) {
        request.setCategory(category.toString())
    }
    if (imageUrls != null) {
        request.addAllImageUrls(imageUrls)
        request.setReplaceImageUrls(true)
    }
    if (lon != null) {
        request.setLon(lon)
    }
    if (lat != null) {
        request.setLat(lat)
    }
    if (quantity != null) {
        request.setQuantity(quantity)
    }
    if (negotiable != null) {
        request.setNegotiable(negotiable)
    }
    if (status != null) {
        request.setStatus(status.literal)
    }
    return request.build()
}

fun SearchFilter.toSearchRequest(): SearchListingsRequest {
    val request =
        SearchListingsRequest
            .newBuilder()
            .setLon(lon)
            .setLat(lat)
            .addAllCategories(categories.map { it.toString() })
            .addAllKinds(kinds.map { it.literal })
            .setSort(sort)
            .setLimit(limit)
            .setOffset(offset)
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
    if (radiusM != null) {
        request.setRadiusM(radiusM)
    }
    return request.build()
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
