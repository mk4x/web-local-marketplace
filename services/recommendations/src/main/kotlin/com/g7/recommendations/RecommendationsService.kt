@file:Suppress("LongMethod", "MagicNumber")

package com.g7.recommendations

import com.g7.catalog.v1.ListingHit
import com.g7.catalog.v1.SearchListingsResponse
import com.g7.recommendations.v1.RecommendationsServiceGrpcKt
import com.g7.recommendations.v1.RecommendedListingsRequest
import com.g7.recommendations.v1.RecordInteractionRequest
import com.g7.recommendations.v1.RecordInteractionResponse
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Types
import java.util.UUID

private const val DEFAULT_PORT = 50054

private const val RECORD_INTERACTION = """
insert into listing_interactions (
    user_id,
    listing_id,
    event_type,
    search_text,
    search_category,
    search_kind,
    search_min_price,
    search_max_price
) values (
    ?,
    ?,
    cast(? as listing_interaction_type),
    ?,
    cast(? as category_path),
    cast(? as listing_kind),
    ?,
    ?
)
"""

private const val RECOMMEND = """
with p as (
    select
        cast(? as uuid) as user_id,
        cast(? as float8) as lon,
        cast(? as float8) as lat,
        cast(? as text) as q,
        cast(? as category_path) as category,
        cast(? as listing_kind) as kind,
        cast(? as numeric) as min_price,
        cast(? as numeric) as max_price,
        cast(cast(? as text[]) as category_path[]) as categories,
        cast(cast(? as text[]) as listing_kind[]) as kinds,
        cast(? as text) as sort_order,
        cast(? as integer) as radius_m,
        cast(? as integer) as page_size,
        cast(? as integer) as page_offset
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
            where i.user_id = c.user_id
              and i.event_type = 'search'
              and i.created_at > now() - interval '90 days'
              and nullif(btrim(i.search_text), '') is not null
              and c.search_vector @@ websearch_to_tsquery(
                  'simple', i.search_text
              )
        ), 0) as text_score,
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
    + text_score * 3
    + case when tsq is null then 0 else ts_rank(search_vector, tsq) * 5 end
    + case when distance_m is null then 0 else 1 / (1 + distance_m / 1000) end
    + 1 / (1 + extract(epoch from now() - updated_at) / 86400)
    desc,
    listing_id
limit (select page_size from origin)
offset (select page_offset from origin)
"""

fun main() {
    val database = RecommendationsDatabase(configuredDataSource())
    val port =
        System.getenv("PORT")?.toIntOrNull()
            ?: DEFAULT_PORT
    val server: Server =
        NettyServerBuilder
            .forPort(port)
            .addService(RecommendationsService(database))
            .build()
            .start()

    Runtime.getRuntime().addShutdownHook(
        Thread {
            server.shutdown()
            database.close()
        },
    )
    server.awaitTermination()
}

class RecommendationsService(
    private val database: RecommendationsDatabase,
) : RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineImplBase() {
    override suspend fun recordInteraction(
        request: RecordInteractionRequest,
    ): RecordInteractionResponse {
        val userId = parseUuid(request.userId, "user id")
        var listingId: UUID? = null
        if (request.hasListingId()) {
            listingId = parseUuid(request.listingId, "listing id")
        }
        database.connection { connection ->
            connection.prepareStatement(RECORD_INTERACTION).use { statement ->
                statement.setObject(1, userId)
                statement.setObject(2, listingId)
                statement.setString(3, request.type)
                setOptionalString(
                    statement,
                    4,
                    request.hasText(),
                    request.text,
                )
                setOptionalString(
                    statement,
                    5,
                    request.hasCategory(),
                    request.category,
                )
                setOptionalString(
                    statement,
                    6,
                    request.hasKind(),
                    request.kind,
                )
                if (request.hasMinPrice()) {
                    statement.setBigDecimal(7, BigDecimal(request.minPrice))
                } else {
                    statement.setNull(7, Types.NUMERIC)
                }
                if (request.hasMaxPrice()) {
                    statement.setBigDecimal(8, BigDecimal(request.maxPrice))
                } else {
                    statement.setNull(8, Types.NUMERIC)
                }
                statement.executeUpdate()
            }
        }
        return RecordInteractionResponse.getDefaultInstance()
    }

    override suspend fun recommendedListings(
        request: RecommendedListingsRequest,
    ): SearchListingsResponse {
        val userId = parseUuid(request.userId, "user id")
        val filter = request.filter
        return database.connection { connection ->
            val response = SearchListingsResponse.newBuilder()
            connection.prepareStatement(RECOMMEND).use { statement ->
                statement.setObject(1, userId)
                statement.setDouble(2, filter.lon)
                statement.setDouble(3, filter.lat)
                setOptionalString(
                    statement,
                    4,
                    filter.hasText() && filter.text.isNotBlank(),
                    filter.text,
                )
                setOptionalString(
                    statement,
                    5,
                    filter.hasCategory(),
                    filter.category,
                )
                setOptionalString(statement, 6, filter.hasKind(), filter.kind)
                if (filter.hasMinPrice()) {
                    statement.setBigDecimal(7, BigDecimal(filter.minPrice))
                } else {
                    statement.setNull(7, Types.NUMERIC)
                }
                if (filter.hasMaxPrice()) {
                    statement.setBigDecimal(8, BigDecimal(filter.maxPrice))
                } else {
                    statement.setNull(8, Types.NUMERIC)
                }
                statement.setArray(
                    9,
                    connection.createArrayOf(
                        "text",
                        filter.categoriesList.toTypedArray(),
                    ),
                )
                statement.setArray(
                    10,
                    connection.createArrayOf(
                        "text",
                        filter.kindsList.toTypedArray(),
                    ),
                )
                if (filter.hasSort()) {
                    statement.setString(11, filter.sort)
                } else {
                    statement.setString(11, "relevance")
                }
                if (filter.hasRadiusM()) {
                    statement.setInt(12, filter.radiusM)
                } else {
                    statement.setNull(12, Types.INTEGER)
                }
                statement.setInt(13, filter.limit)
                statement.setInt(14, filter.offset)
                statement.executeQuery().use { resultSet ->
                    while (resultSet.next()) {
                        val hit =
                            ListingHit
                                .newBuilder()
                                .setId(resultSet.getString("listing_id"))
                                .setTitle(resultSet.getString("title"))
                                .setKind(resultSet.getString("kind"))
                                .setDistanceM(resultSet.getDouble("distance_m"))
                        val price = resultSet.getBigDecimal("price_amount")
                        if (price != null) {
                            hit.setPrice(price.toPlainString())
                        }
                        val currency = resultSet.getString("price_currency")
                        if (currency != null) {
                            hit.setCurrency(currency)
                        }
                        val thumbnail = resultSet.getString("thumbnail")
                        if (thumbnail != null) {
                            hit.setThumbnail(thumbnail)
                        }
                        response.addHits(hit)
                    }
                }
            }
            response.build()
        }
    }
}

class RecommendationsDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    suspend fun <T> connection(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) { dataSource.connection.use(block) }

    override fun close() = dataSource.close()
}

private fun configuredDataSource(): HikariDataSource =
    HikariDataSource(
        HikariConfig().apply {
            jdbcUrl =
                System.getenv("DB_URL")
                    ?: "jdbc:postgresql://localhost:5432/app"
            username = System.getenv("DB_USER") ?: "app"
            password = System.getenv("DB_PASSWORD") ?: "app"
        },
    )

private fun setOptionalString(
    statement: PreparedStatement,
    index: Int,
    isSet: Boolean,
    value: String,
) {
    if (isSet) {
        statement.setString(index, value)
    } else {
        statement.setString(index, null)
    }
}

private fun parseUuid(
    value: String,
    label: String,
): UUID =
    runCatching {
        UUID.fromString(value)
    }.getOrElse { fail(Status.INVALID_ARGUMENT, "Invalid $label") }

private fun fail(
    status: Status,
    message: String,
): Nothing = throw StatusException(status.withDescription(message))
