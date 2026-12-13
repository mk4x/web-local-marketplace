@file:Suppress("LongParameterList")

package com.g7

import com.g7.database.jooq.enums.ListingInteractionType
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.db.types.CategoryPath
import com.g7.db.types.EmailAddress
import com.g7.listing.ListingEdit
import com.g7.listing.NewListing
import com.g7.listing.SearchFilter
import com.g7.listing.createListings
import com.g7.listing.editListings
import com.g7.recommendation.ListingInteraction
import com.g7.recommendation.recommendedListings
import com.g7.recommendation.recordInteraction
import com.g7.user.NewUser
import com.g7.user.createUsers
import org.jooq.exception.DataAccessException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
<<<<<<< HEAD
import kotlin.test.assertTrue

class RecommendationTest : DbTest() {
    private val viewer = NewUser(EmailAddress("viewer@example.com"), "Viewer")
    private val seller = NewUser(EmailAddress("seller@example.com"), "Seller")

    private fun listing(
        title: String,
        category: CategoryPath,
        sellerId: UUID = seller.id,
        kind: ListingKind = ListingKind.sale,
        price: String? = "100.00",
        lon: Double = 10.40,
        lat: Double = 55.39,
        description: String = "",
    ) = NewListing(
        sellerId = sellerId,
        title = title,
        category = category,
        lon = lon,
        lat = lat,
        city = "Odense",
        price = price?.toBigDecimal(),
        kind = kind,
        description = description,
    )

    @Test
    fun `recommendations rank listings related to viewed listings`() {
        db.createUsers(listOf(viewer, seller))
        val bike =
            listing(
                "Red bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
            )
        val car =
            listing(
                "Blue car",
                CategoryPath(listOf("vehicles")),
            )
        val lamp =
            listing(
                "Desk lamp",
                CategoryPath(listOf("home")),
            )
        db.createListings(listOf(bike, car, lamp))

        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                listingId = bike.id,
            ),
        )

        val results =
            db.recommendedListings(
                viewer.id,
                SearchFilter(lon = 10.39, lat = 55.40),
            )

        assertEquals(car.id, results.first().id)
        assertEquals(
            setOf(bike.id, car.id, lamp.id),
            results.map { it.id }.toSet(),
        )
    }

    @Test
    fun `cold start excludes own and unavailable listings`() {
        db.createUsers(listOf(viewer, seller))
        val available = listing("Available", CategoryPath(listOf("home")))
        val own =
            listing(
                "Own listing",
                CategoryPath(listOf("home")),
                sellerId = viewer.id,
            )
        val removed = listing("Removed", CategoryPath(listOf("home")))
        val reserved = listing("Reserved", CategoryPath(listOf("home")))
        val sold = listing("Sold", CategoryPath(listOf("home")))
        val expired = listing("Expired", CategoryPath(listOf("home")))
        db.createListings(
            listOf(available, own, removed, reserved, sold, expired),
        )
        val statuses =
            listOf(
                ListingStatus.removed,
                ListingStatus.reserved,
                ListingStatus.sold,
                ListingStatus.expired,
            )
        db.editListings(
            listOf(removed, reserved, sold, expired).mapIndexed { index, item ->
                ListingEdit(
                    listingId = item.id,
                    sellerId = seller.id,
                    expectedVersion = 1,
                    reason = "change status $index",
                    status = statuses[index],
                )
            },
        )

        val ids = db.recommendedListings(viewer.id, filter()).map { it.id }

        assertEquals(listOf(available.id), ids)
    }

    @Test
    fun `recently seen listings are fallback recommendations`() {
        db.createUsers(listOf(viewer, seller))
        val viewed = listing("Viewed", CategoryPath(listOf("vehicles")))
        val impressed = listing("Impressed", CategoryPath(listOf("vehicles")))
        val unseen = listing("Unseen", CategoryPath(listOf("vehicles")))
        db.createListings(listOf(viewed, impressed, unseen))
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                viewed.id,
            ),
        )
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.impression,
                impressed.id,
            ),
        )

        val recent = db.recommendedListings(viewer.id, filter()).map { it.id }
        assertEquals(unseen.id, recent.first())
        assertEquals(setOf(unseen.id, viewed.id, impressed.id), recent.toSet())

        db.execute(
            """
            update listing_interactions
            set created_at = now() - interval '31 days'
            where user_id = ?
            """.trimIndent(),
            viewer.id,
        )

        val afterRetention =
            db
                .recommendedListings(
                    viewer.id,
                    filter(),
                ).map { it.id }
        assertTrue(
            afterRetention.containsAll(
                listOf(viewed.id, impressed.id, unseen.id),
            ),
        )
    }

    @Test
    fun `search and list filters are applied together`() {
        db.createUsers(listOf(viewer, seller))
        val redBike =
            listing(
                "Red bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                description = "road bicycle",
                price = "100.00",
            )
        val blueFree =
            listing(
                "Blue bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                kind = ListingKind.free,
                price = null,
                description = "city bicycle",
            )
        val lamp =
            listing(
                "Desk lamp",
                CategoryPath(listOf("home")),
                price = "200.00",
            )
        val farBike =
            listing(
                "Far bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                lon = 12.57,
                lat = 55.68,
                price = "150.00",
            )
        db.createListings(listOf(redBike, blueFree, lamp, farBike))

        val ids =
            db
                .recommendedListings(
                    viewer.id,
                    filter(
                        text = "bicycle",
                        categories = listOf(CategoryPath(listOf("vehicles"))),
                        kinds = listOf(ListingKind.sale),
                        minPrice = "50.00",
                        maxPrice = "120.00",
                        radiusM = 5_000,
                        sort = "price_asc",
                    ),
                ).map { it.id }

        assertEquals(listOf(redBike.id), ids)
    }

    @Test
    fun `kind and search interactions influence ranking`() {
        db.createUsers(listOf(viewer, seller))
        val viewedFree =
            listing(
                "Viewed free item",
                CategoryPath(listOf("home")),
                kind = ListingKind.free,
                price = null,
            )
        val free =
            listing(
                "Free item",
                CategoryPath(listOf("home")),
                kind = ListingKind.free,
                price = null,
            )
        val sale = listing("Sale item", CategoryPath(listOf("home")))
        db.createListings(listOf(viewedFree, free, sale))
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                viewedFree.id,
            ),
        )

        val ids = db.recommendedListings(viewer.id, filter()).map { it.id }

        assertEquals(free.id, ids.first())
        assertTrue(ids.contains(viewedFree.id))

        db.recordInteraction(
            ListingInteraction(
                userId = viewer.id,
                type = ListingInteractionType.search,
                category = CategoryPath(listOf("home")),
                kind = ListingKind.sale,
            ),
        )
        assertTrue(
            db.recommendedListings(viewer.id, filter()).containsAny {
                it.id ==
                    sale.id
            },
        )
    }

    @Test
    fun `search events do not require a listing`() {
        db.createUsers(listOf(viewer, seller))
        val bike = listing("Bicycle", CategoryPath(listOf("vehicles", "bikes")))
        val lamp = listing("Lamp", CategoryPath(listOf("home")))
        db.createListings(listOf(bike, lamp))

        db.recordInteraction(
            ListingInteraction(
                userId = viewer.id,
                type = ListingInteractionType.search,
                text = "bicycle",
                category = CategoryPath(listOf("vehicles")),
            ),
        )

        assertEquals(
            bike.id,
            db.recommendedListings(viewer.id, filter()).first().id,
        )
    }

    @Test
    fun `blank text behaves like no text filter`() {
        db.createUsers(listOf(viewer, seller))
        val item = listing("Item", CategoryPath(listOf("home")))
        db.createListings(listOf(item))

        assertEquals(
            listOf(item.id),
            db
                .recommendedListings(
                    viewer.id,
                    filter(text = "   "),
                ).map { it.id },
||||||| parent of 2d387fb (squash)
=======
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecommendationTest : DbTest() {
    private val viewer = NewUser(EmailAddress("viewer@example.com"), "Viewer")
    private val seller = NewUser(EmailAddress("seller@example.com"), "Seller")

    private fun listing(
        title: String,
        category: CategoryPath,
        sellerId: UUID = seller.id,
        kind: ListingKind = ListingKind.sale,
        price: String? = "100.00",
        lon: Double = 10.40,
        lat: Double = 55.39,
        description: String = "",
    ) = NewListing(
        sellerId = sellerId,
        title = title,
        category = category,
        lon = lon,
        lat = lat,
        city = "Odense",
        price = price?.toBigDecimal(),
        kind = kind,
        description = description,
    )

    @Test
    fun `recommendations rank listings related to viewed listings`() {
        db.createUsers(listOf(viewer, seller))
        val bike =
            listing(
                "Red bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
            )
        val car =
            listing(
                "Blue car",
                CategoryPath(listOf("vehicles")),
            )
        val lamp =
            listing(
                "Desk lamp",
                CategoryPath(listOf("home")),
            )
        db.createListings(listOf(bike, car, lamp))

        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                listingId = bike.id,
            ),
        )

        val results =
            db.recommendedListings(
                viewer.id,
                SearchFilter(lon = 10.39, lat = 55.40),
            )

        assertEquals(car.id, results.first().id)
        assertEquals(setOf(car.id, lamp.id), results.map { it.id }.toSet())
    }

    @Test
    fun `cold start excludes own and unavailable listings`() {
        db.createUsers(listOf(viewer, seller))
        val available = listing("Available", CategoryPath(listOf("home")))
        val own =
            listing(
                "Own listing",
                CategoryPath(listOf("home")),
                sellerId = viewer.id,
            )
        val removed = listing("Removed", CategoryPath(listOf("home")))
        val reserved = listing("Reserved", CategoryPath(listOf("home")))
        val sold = listing("Sold", CategoryPath(listOf("home")))
        val expired = listing("Expired", CategoryPath(listOf("home")))
        db.createListings(
            listOf(available, own, removed, reserved, sold, expired),
        )
        val statuses =
            listOf(
                ListingStatus.removed,
                ListingStatus.reserved,
                ListingStatus.sold,
                ListingStatus.expired,
            )
        db.editListings(
            listOf(removed, reserved, sold, expired).mapIndexed { index, item ->
                ListingEdit(
                    listingId = item.id,
                    sellerId = seller.id,
                    expectedVersion = 1,
                    reason = "change status $index",
                    status = statuses[index],
                )
            },
        )

        val ids = db.recommendedListings(viewer.id, filter()).map { it.id }

        assertEquals(listOf(available.id), ids)
    }

    @Test
    fun `views and impressions are suppressed only while recent`() {
        db.createUsers(listOf(viewer, seller))
        val viewed = listing("Viewed", CategoryPath(listOf("vehicles")))
        val impressed = listing("Impressed", CategoryPath(listOf("vehicles")))
        val unseen = listing("Unseen", CategoryPath(listOf("vehicles")))
        db.createListings(listOf(viewed, impressed, unseen))
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                viewed.id,
            ),
        )
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.impression,
                impressed.id,
            ),
        )

        val recent = db.recommendedListings(viewer.id, filter()).map { it.id }
        assertEquals(listOf(unseen.id), recent)

        db.execute(
            """
            update listing_interactions
            set created_at = now() - interval '31 days'
            where user_id = ?
            """.trimIndent(),
            viewer.id,
        )

        val afterRetention =
            db
                .recommendedListings(
                    viewer.id,
                    filter(),
                ).map { it.id }
        assertTrue(
            afterRetention.containsAll(
                listOf(viewed.id, impressed.id, unseen.id),
            ),
        )
    }

    @Test
    fun `search and list filters are applied together`() {
        db.createUsers(listOf(viewer, seller))
        val redBike =
            listing(
                "Red bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                description = "road bicycle",
                price = "100.00",
            )
        val blueFree =
            listing(
                "Blue bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                kind = ListingKind.free,
                price = null,
                description = "city bicycle",
            )
        val lamp =
            listing(
                "Desk lamp",
                CategoryPath(listOf("home")),
                price = "200.00",
            )
        val farBike =
            listing(
                "Far bicycle",
                CategoryPath(listOf("vehicles", "bikes")),
                lon = 12.57,
                lat = 55.68,
                price = "150.00",
            )
        db.createListings(listOf(redBike, blueFree, lamp, farBike))

        val ids =
            db
                .recommendedListings(
                    viewer.id,
                    filter(
                        text = "bicycle",
                        categories = listOf(CategoryPath(listOf("vehicles"))),
                        kinds = listOf(ListingKind.sale),
                        minPrice = "50.00",
                        maxPrice = "120.00",
                        radiusM = 5_000,
                        sort = "price_asc",
                    ),
                ).map { it.id }

        assertEquals(listOf(redBike.id), ids)
    }

    @Test
    fun `kind and search interactions influence ranking`() {
        db.createUsers(listOf(viewer, seller))
        val viewedFree =
            listing(
                "Viewed free item",
                CategoryPath(listOf("home")),
                kind = ListingKind.free,
                price = null,
            )
        val free =
            listing(
                "Free item",
                CategoryPath(listOf("home")),
                kind = ListingKind.free,
                price = null,
            )
        val sale = listing("Sale item", CategoryPath(listOf("home")))
        db.createListings(listOf(viewedFree, free, sale))
        db.recordInteraction(
            ListingInteraction(
                viewer.id,
                ListingInteractionType.view,
                viewedFree.id,
            ),
        )

        val ids = db.recommendedListings(viewer.id, filter()).map { it.id }

        assertEquals(free.id, ids.first())
        assertFalse(ids.contains(viewedFree.id))

        db.recordInteraction(
            ListingInteraction(
                userId = viewer.id,
                type = ListingInteractionType.search,
                category = CategoryPath(listOf("home")),
                kind = ListingKind.sale,
            ),
        )
        assertTrue(
            db.recommendedListings(viewer.id, filter()).containsAny {
                it.id ==
                    sale.id
            },
        )
    }

    @Test
    fun `search events do not require a listing`() {
        db.createUsers(listOf(viewer, seller))
        val bike = listing("Bicycle", CategoryPath(listOf("vehicles", "bikes")))
        val lamp = listing("Lamp", CategoryPath(listOf("home")))
        db.createListings(listOf(bike, lamp))

        db.recordInteraction(
            ListingInteraction(
                userId = viewer.id,
                type = ListingInteractionType.search,
                text = "bicycle",
                category = CategoryPath(listOf("vehicles")),
            ),
        )

        assertEquals(
            bike.id,
            db.recommendedListings(viewer.id, filter()).first().id,
>>>>>>> 2d387fb (squash)
        )
    }

    @Test
    fun `blank text behaves like no text filter`() {
        db.createUsers(listOf(viewer, seller))
        val item = listing("Item", CategoryPath(listOf("home")))
        db.createListings(listOf(item))

        assertEquals(
            listOf(item.id),
            db
                .recommendedListings(
                    viewer.id,
                    filter(text = "   "),
                ).map { it.id },
        )
    }

    @Test
    fun `non search events require a listing`() {
        db.createUsers(listOf(viewer, seller))

        assertFailsWith<DataAccessException> {
            db.recordInteraction(
                ListingInteraction(viewer.id, ListingInteractionType.view),
            )
        }
    }

    @Test
    fun `pagination returns stable slices and empty pages`() {
        db.createUsers(listOf(viewer, seller))
        val listings =
            (1..3).map { number ->
                listing("Listing $number", CategoryPath(listOf("home")))
            }
        db.createListings(listings)

        val all = db.recommendedListings(viewer.id, filter()).map { it.id }
        val page =
            db
                .recommendedListings(
                    viewer.id,
                    filter().copy(limit = 1, offset = 1),
                ).map { it.id }
        val empty =
            db
                .recommendedListings(
                    viewer.id,
                    filter().copy(limit = 1, offset = all.size),
                ).map { it.id }

        assertEquals(all.drop(1).take(1), page)
        assertTrue(empty.isEmpty())
    }

    private fun filter(
        text: String? = null,
        categories: List<CategoryPath> = emptyList(),
        kinds: List<ListingKind> = emptyList(),
        minPrice: String? = null,
        maxPrice: String? = null,
        radiusM: Int? = null,
        sort: String = "relevance",
    ) = SearchFilter(
        lon = 10.39,
        lat = 55.40,
        text = text,
        categories = categories,
        kinds = kinds,
        minPrice = minPrice?.toBigDecimal(),
        maxPrice = maxPrice?.toBigDecimal(),
        radiusM = radiusM,
        sort = sort,
    )

    private fun <T> List<T>.containsAny(predicate: (T) -> Boolean) =
        any(predicate)
}
