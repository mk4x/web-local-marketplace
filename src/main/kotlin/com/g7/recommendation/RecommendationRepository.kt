@file:Suppress("MatchingDeclarationName")

package com.g7.recommendation

import com.g7.database.jooq.Tables.LISTING_INTERACTIONS
import com.g7.database.jooq.enums.ListingInteractionType
import com.g7.database.jooq.enums.ListingKind
import com.g7.db.fetchRows
import com.g7.db.read
import com.g7.db.types.CategoryPath
import com.g7.listing.ListingHit
import com.g7.listing.SearchFilter
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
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

fun DSLContext.recordInteraction(interaction: ListingInteraction) {
    val category =
        DSL.field(
            "cast(? as category_path)",
            LISTING_INTERACTIONS.SEARCH_CATEGORY.dataType,
            interaction.category?.toString(),
        )
    insertInto(LISTING_INTERACTIONS)
        .set(LISTING_INTERACTIONS.USER_ID, checkNotNull(interaction.userId))
        .set(LISTING_INTERACTIONS.LISTING_ID, interaction.listingId)
        .set(LISTING_INTERACTIONS.EVENT_TYPE, interaction.type)
        .set(LISTING_INTERACTIONS.SEARCH_TEXT, interaction.text)
        .set(
            LISTING_INTERACTIONS.SEARCH_CATEGORY,
            category,
        ).set(LISTING_INTERACTIONS.SEARCH_KIND, interaction.kind)
        .set(LISTING_INTERACTIONS.SEARCH_MIN_PRICE, interaction.minPrice)
        .set(LISTING_INTERACTIONS.SEARCH_MAX_PRICE, interaction.maxPrice)
        .execute()
}

fun DSLContext.recommendedListings(
    userId: UUID,
    filter: SearchFilter,
): List<ListingHit> =
    fetchRows(RECOMMEND, filter.toRecommendationRow(userId)).map {
        it.toListingHit()
    }

private const val RECOMMEND =
    """
    with p as (
        select * from jsonb_to_record(cast(? as jsonb)) as p(
            user_id uuid,
            lon float8,
            lat float8,
            q text,
            category category_path,
            kind listing_kind,
            min_price numeric,
            max_price numeric,
            categories category_path[],
            kinds listing_kind[],
            sort_order text,
            radius_m integer,
            page_size integer,
            page_offset integer
        )
    ), origin as (
        select
            p.*,
            cast(
                st_setsrid(st_makepoint(p.lon, p.lat),
                4326
            ) as geography) as pt,
            websearch_to_tsquery('simple', p.q) as tsq
        from p
    ), candidates as (
        select
            l.listing_id,
            l.title,
            (l.price).amount as price_amount,
            (l.price).currency as price_currency,
            cast(l.image_urls[1] as text) as thumbnail,
            st_distance(l.location, o.pt) as distance_m,
            l.category,
            l.kind,
            l.updated_at,
            l.search_vector,
<<<<<<< HEAD
            case when exists (
                select 1
                from listing_interactions seen
                where seen.user_id = o.user_id
                  and seen.listing_id = l.listing_id
                  and seen.event_type in ('view', 'impression')
                  and seen.created_at > now() - interval '30 days'
            ) then 1 else 0 end as recently_seen,
            o.user_id,
            o.tsq,
            o.pt,
            o.sort_order,
            o.page_size,
            o.page_offset
        from current_listings l
        cross join origin o
        where l.status = 'active'
          and l.visible_during @> now()
          and l.seller_id <> o.user_id
          and (o.tsq is null or l.search_vector @@ o.tsq)
          and (o.category is null or l.category <@ o.category)
          and (o.kind is null or l.kind = o.kind)
          and (
              coalesce(cardinality(o.categories), 0) = 0
              or exists (
                  select 1
                  from unnest(o.categories) category
                  where l.category <@ category
              )
          )
          and (
              coalesce(cardinality(o.kinds), 0) = 0
              or l.kind = any(o.kinds)
          )
          and (o.min_price is null or (l.price).amount >= o.min_price)
          and (o.max_price is null or (l.price).amount <= o.max_price)
          and (o.radius_m is null or st_dwithin(l.location, o.pt, o.radius_m))
    ), scores as (
        select
            c.*,
            coalesce((
                select sum(case when i.event_type = 'search' then 2 else 1 end)
                from listing_interactions i
                left join current_listings viewed
                on viewed.listing_id = i.listing_id
                where i.user_id = c.user_id
                  and i.created_at > now() - interval '90 days'
                  and (
                      (i.search_category is not null and (
                          c.category <@ i.search_category
                          or i.search_category <@ c.category
                      ))
                      or (viewed.category is not null and (
                          c.category <@ viewed.category
                          or viewed.category <@ c.category
                      ))
                  )
            ), 0) as category_score,
            coalesce((
                select sum(1)
                from listing_interactions i
                left join current_listings viewed
                on viewed.listing_id = i.listing_id
                where i.user_id = c.user_id
                  and i.created_at > now() - interval '90 days'
                  and (i.search_kind = c.kind or viewed.kind = c.kind)
            ), 0) as kind_score
        from candidates c
    )
    select
        listing_id,
        title,
    cast(kind as text) as kind,
        price_amount,
        price_currency,
        thumbnail,
        distance_m
    from scores
    order by
        case when sort_order = 'relevance' then recently_seen else 0 end asc,
        case when sort_order = 'price_asc'
            then coalesce(price_amount, 999999999999) end asc,
        case when sort_order = 'price_desc'
            then coalesce(price_amount, -1) end desc,
        case when sort_order = 'newest' then updated_at end desc,
        case when sort_order = 'distance' then distance_m end asc,
        category_score * 4
        + kind_score * 2
        + case when tsq is null then 0 else ts_rank(search_vector, tsq) * 5 end
        + case when distance_m is null then 0 else 1 / (1 + distance_m / 1000) end
        + 1 / (1 + extract(epoch from now() - updated_at) / 86400)
        desc,
        listing_id
    limit (select page_size from origin)
    offset (select page_offset from origin)
    """.trimIndent()

private fun SearchFilter.toRecommendationRow(userId: UUID) =
    mapOf(
        "user_id" to userId,
        "lon" to lon,
        "lat" to lat,
        "q" to text?.takeIf { it.isNotBlank() },
||||||| parent of 2d387fb (squash)
=======
            o.user_id,
            o.tsq,
            o.pt,
            o.sort_order,
            o.page_size,
            o.page_offset
        from current_listings l
        cross join origin o
        where l.status = 'active'
          and l.visible_during @> now()
          and l.seller_id <> o.user_id
          and (o.tsq is null or l.search_vector @@ o.tsq)
          and (o.category is null or l.category <@ o.category)
          and (o.kind is null or l.kind = o.kind)
          and (
              coalesce(cardinality(o.categories), 0) = 0
              or exists (
                  select 1
                  from unnest(o.categories) category
                  where l.category <@ category
              )
          )
          and (
              coalesce(cardinality(o.kinds), 0) = 0
              or l.kind = any(o.kinds)
          )
          and (o.min_price is null or (l.price).amount >= o.min_price)
          and (o.max_price is null or (l.price).amount <= o.max_price)
          and (o.radius_m is null or st_dwithin(l.location, o.pt, o.radius_m))
          and not exists (
              select 1
              from listing_interactions seen
              where seen.user_id = o.user_id
                and seen.listing_id = l.listing_id
                and seen.event_type in ('view', 'impression')
                and seen.created_at > now() - interval '30 days'
          )
    ), scores as (
        select
            c.*,
            coalesce((
                select sum(case when i.event_type = 'search' then 2 else 1 end)
                from listing_interactions i
                left join current_listings viewed
                on viewed.listing_id = i.listing_id
                where i.user_id = c.user_id
                  and i.created_at > now() - interval '90 days'
                  and (
                      (i.search_category is not null and (
                          c.category <@ i.search_category
                          or i.search_category <@ c.category
                      ))
                      or (viewed.category is not null and (
                          c.category <@ viewed.category
                          or viewed.category <@ c.category
                      ))
                  )
            ), 0) as category_score,
            coalesce((
                select sum(1)
                from listing_interactions i
                left join current_listings viewed
                on viewed.listing_id = i.listing_id
                where i.user_id = c.user_id
                  and i.created_at > now() - interval '90 days'
                  and (i.search_kind = c.kind or viewed.kind = c.kind)
            ), 0) as kind_score
        from candidates c
    )
    select
        listing_id,
        title,
    cast(kind as text) as kind,
        price_amount,
        price_currency,
        thumbnail,
        distance_m
    from scores
    order by
        case when sort_order = 'price_asc'
            then coalesce(price_amount, 999999999999) end asc,
        case when sort_order = 'price_desc'
            then coalesce(price_amount, -1) end desc,
        case when sort_order = 'newest' then updated_at end desc,
        case when sort_order = 'distance' then distance_m end asc,
        category_score * 4
        + kind_score * 2
        + case when tsq is null then 0 else ts_rank(search_vector, tsq) * 5 end
        + case when distance_m is null then 0 else 1 / (1 + distance_m / 1000) end
        + 1 / (1 + extract(epoch from now() - updated_at) / 86400)
        desc,
        listing_id
    limit (select page_size from origin)
    offset (select page_offset from origin)
    """.trimIndent()

private fun SearchFilter.toRecommendationRow(userId: UUID) =
    mapOf(
        "user_id" to userId,
        "lon" to lon,
        "lat" to lat,
        "q" to text?.takeIf { it.isNotBlank() },
>>>>>>> 2d387fb (squash)
        "category" to category?.toString(),
        "kind" to kind?.literal,
        "categories" to categories.map { it.toString() },
        "kinds" to kinds.map { it.literal },
        "min_price" to minPrice,
        "max_price" to maxPrice,
        "sort_order" to sort,
        "radius_m" to radiusM,
        "page_size" to limit,
        "page_offset" to offset,
    )

private val ID =
    org.jooq.impl.DSL
        .field("listing_id", UUID::class.java)
private val TITLE =
    org.jooq.impl.DSL
        .field("title", String::class.java)
private val KIND =
    org.jooq.impl.DSL
        .field("kind", String::class.java)
private val PRICE =
    org.jooq.impl.DSL.field(
        "price_amount",
        BigDecimal::class.java,
    )
private val CURRENCY =
    org.jooq.impl.DSL.field(
        "price_currency",
        String::class.java,
    )
private val THUMBNAIL =
    org.jooq.impl.DSL
        .field("thumbnail", String::class.java)
private val DISTANCE =
    org.jooq.impl.DSL.field(
        "distance_m",
        Double::class.javaObjectType,
    )

private fun Record.toListingHit() =
    ListingHit(
        id = read(ID),
        title = read(TITLE),
        kind = ListingKind.lookupLiteral(read(KIND))!!,
        price = read(PRICE),
        currency = read(CURRENCY),
        thumbnail = read(THUMBNAIL),
        distanceM = read(DISTANCE),
    )

