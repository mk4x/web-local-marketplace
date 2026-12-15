package com.g7.listing

import com.g7.catalog.v1.CreateListingRequest
import com.g7.catalog.v1.EditListingRequest
import com.g7.catalog.v1.SearchListingsRequest
import com.g7.database.jooq.enums.DeliveryOption
import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.db.types.CategoryPath
import java.util.UUID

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
            .setReplaceDelivery(true)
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
    condition?.let { request.setCondition(it.literal) }
    setEditCollections(request)
    request.setClearPrice(clearPrice).setClearCondition(clearCondition)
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

private fun ListingEdit.setEditCollections(
    request: EditListingRequest.Builder,
) {
    imageUrls?.let { request.addAllImageUrls(it).setReplaceImageUrls(true) }
    tags?.let { request.addAllTags(it).setReplaceTags(true) }
    delivery?.let { options ->
        request
            .addAllDelivery(
                options.map { it.literal },
            ).setReplaceDelivery(true)
    }
}

fun CreateListingRequest.toNewListing(seller: UUID): NewListing =
    NewListing(
        sellerId = seller,
        title = title,
        category = CategoryPath.parse(category),
        lon = lon,
        lat = lat,
        city = city,
        price = price.takeIf { hasPrice() }?.toBigDecimal(),
        description = description,
        tags = tagsList,
        imageUrls = imageUrlsList,
        kind = if (hasKind()) ListingKind.valueOf(kind) else ListingKind.sale,
        condition =
            condition.takeIf { hasCondition() }?.let(
                ListingCondition::valueOf,
            ),
        negotiable = negotiable,
        quantity = if (hasQuantity()) quantity else 1,
        delivery =
            if (replaceDelivery || deliveryCount > 0) {
                deliveryList.map(DeliveryOption::valueOf)
            } else {
                listOf(DeliveryOption.pickup)
            },
        postalCode = postalCode.takeIf { hasPostalCode() },
        country = if (hasCountry()) country else "dk",
        visibleDays = if (hasVisibleDays()) visibleDays else 30,
        currency = if (hasCurrency()) currency.lowercase() else "dkk",
    )

fun EditListingRequest.toListingEdit(
    listing: UUID,
    seller: UUID,
): ListingEdit =
    ListingEdit(
        listingId = listing,
        sellerId = seller,
        expectedVersion = expectedVersion,
        reason = reason,
        title = title.takeIf { hasTitle() },
        description = description.takeIf { hasDescription() },
        price = price.takeIf { hasPrice() }?.toBigDecimal(),
        kind = kind.takeIf { hasKind() }?.let(ListingKind::valueOf),
        category = category.takeIf { hasCategory() }?.let(CategoryPath::parse),
        tags = tagsList.takeIf { replaceTags },
        imageUrls = imageUrlsList.takeIf { replaceImageUrls },
        lon = lon.takeIf { hasLon() },
        lat = lat.takeIf { hasLat() },
        quantity = quantity.takeIf { hasQuantity() },
        negotiable = negotiable.takeIf { hasNegotiable() },
        condition =
            condition.takeIf { hasCondition() }?.let(
                ListingCondition::valueOf,
            ),
        delivery =
            deliveryList
                .takeIf {
                    replaceDelivery
                }?.map(DeliveryOption::valueOf),
        status =
            status.takeIf { hasStatus() }?.let(
                ListingStatus::valueOf,
            ),
        clearPrice = clearPrice,
        clearCondition = clearCondition,
    )

fun SearchListingsRequest.toSearchFilter(): SearchFilter =
    SearchFilter(
        lon = lon,
        lat = lat,
        text = text.takeIf { hasText() },
        category = category.takeIf { hasCategory() }?.let(CategoryPath::parse),
        kind = kind.takeIf { hasKind() }?.let(ListingKind::valueOf),
        categories = categoriesList.map(CategoryPath::parse),
        kinds = kindsList.map(ListingKind::valueOf),
        minPrice = minPrice.takeIf { hasMinPrice() }?.toBigDecimal(),
        maxPrice = maxPrice.takeIf { hasMaxPrice() }?.toBigDecimal(),
        sort = if (hasSort()) sort else "relevance",
        radiusM = radiusM.takeIf { hasRadiusM() },
        limit = limit,
        offset = offset,
    )
