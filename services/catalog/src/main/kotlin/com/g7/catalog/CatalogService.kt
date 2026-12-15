@file:Suppress(
    "LongMethod",
    "MagicNumber",
    "TooGenericExceptionCaught",
)

package com.g7.catalog

import com.g7.catalog.v1.CatalogServiceGrpcKt
import com.g7.catalog.v1.CreateListingRequest
import com.g7.catalog.v1.EditListingRequest
import com.g7.catalog.v1.GetListingHistoryRequest
import com.g7.catalog.v1.GetListingHistoryResponse
import com.g7.catalog.v1.GetListingsBySellerRequest
import com.g7.catalog.v1.GetListingsRequest
import com.g7.catalog.v1.GetListingsResponse
import com.g7.catalog.v1.Listing
import com.g7.catalog.v1.ListingHit
import com.g7.catalog.v1.ListingRevision
import com.g7.catalog.v1.SearchListingsRequest
import com.g7.catalog.v1.SearchListingsResponse
import com.google.protobuf.Timestamp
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
import java.sql.ResultSet
import java.sql.Types
import java.time.OffsetDateTime
import java.util.UUID

private const val DEFAULT_PORT = 50052

private const val SEARCH_LISTINGS = """
with p as (
    select
        cast(? as float8) as lon,
        cast(? as float8) as lat,
        cast(? as text) as q,
        cast(? as category_path) as category,
        cast(? as listing_kind) as kind,
        cast(cast(? as text[]) as category_path[]) as categories,
        cast(cast(? as text[]) as listing_kind[]) as kinds,
        cast(? as numeric) as min_price,
        cast(? as numeric) as max_price,
        cast(? as text) as sort_order,
        cast(? as integer) as radius_m,
        cast(? as integer) as page_size,
        cast(? as integer) as page_offset
), origin as (
    select
        cast(st_setsrid(st_makepoint(lon, lat), 4326) as geography) as pt,
        websearch_to_tsquery('simple', q) as tsq
    from p
)
select
    l.listing_id,
    l.title,
    cast(l.kind as text) as kind,
    (l.price).amount as price_amount,
    (l.price).currency as price_currency,
    cast(l.image_urls[1] as text) as thumbnail,
    st_distance(l.location, o.pt) as distance_m
from current_listings l, p, origin o
where
    l.status = 'active'
    and l.visible_during @> now()
    and (o.tsq is null or l.search_vector @@ o.tsq)
    and (p.category is null or l.category <@ p.category)
    and (p.kind is null or l.kind = p.kind)
    and (coalesce(cardinality(p.categories), 0) = 0
        or exists (select 1 from unnest(p.categories) c where l.category <@ c))
    and (coalesce(cardinality(p.kinds), 0) = 0 or l.kind = any(p.kinds))
    and (p.min_price is null or (l.price).amount >= p.min_price)
    and (p.max_price is null or (l.price).amount <= p.max_price)
    and (p.radius_m is null or st_dwithin(l.location, o.pt, p.radius_m))
order by
    case when p.sort_order = 'price_asc'
        then coalesce((l.price).amount, 999999999999) end asc,
    case when p.sort_order = 'price_desc'
        then coalesce((l.price).amount, -1) end desc,
    case when p.sort_order = 'newest' then l.updated_at end desc,
    case when p.sort_order = 'distance' then l.location <-> o.pt end asc,
    ts_rank(l.search_vector, o.tsq) desc,
    l.location <-> o.pt,
    l.listing_id
limit (select page_size from p) offset (select page_offset from p)
"""

private const val LISTING_COLUMNS = """
    l.listing_id,
    l.seller_id,
    u.display_name as seller_name,
    l.version,
    l.updated_at,
    l.title,
    l.description,
    cast(l.category as text) as category,
    cast(l.tags as text[]) as tags,
    cast(l.image_urls as text[]) as image_urls,
    cast(l.kind as text) as kind,
    cast(l.status as text) as status,
    cast(l.condition as text) as condition,
    (l.price).amount as price_amount,
    (l.price).currency as price_currency,
    l.price_negotiable,
    l.quantity,
    cast(l.delivery as text[]) as delivery,
    st_x(cast(l.location as geometry)) as lon,
    st_y(cast(l.location as geometry)) as lat
"""

private const val EDIT_LISTING = """
with r as (
    select
        cast(? as uuid) as listing_id,
        cast(? as uuid) as seller_id,
        cast(? as bigint) as version,
        cast(? as text) as change_reason,
        cast(? as text) as title,
        cast(? as text) as description,
        cast(? as numeric) as price,
        cast(? as listing_kind) as kind,
        cast(? as category_path) as category,
        cast(? as text[]) as image_urls,
        cast(? as float8) as lon,
        cast(? as float8) as lat,
        cast(? as integer) as quantity,
        cast(? as boolean) as price_negotiable,
        cast(? as listing_status) as status
), cur as (
    select c.*
    from listings_current c
    join r on
        r.listing_id = c.listing_id
        and r.version = c.version
        and r.seller_id = c.seller_id
    for update of c
), v as (
    insert into listing_versions (
        listing_id,
        version,
        prev_version,
        created_by,
        change_reason,
        title,
        description,
        category,
        tags,
        attributes,
        image_urls,
        kind,
        status,
        condition,
        price,
        budget,
        price_negotiable,
        quantity,
        delivery,
        location,
        pickup_address,
        pickup_radius,
        visible_during,
        pickup_windows,
        relist_every,
        is_deleted
    )
    select
        cur.listing_id,
        cur.version + 1,
        cur.version,
        cur.seller_id,
        r.change_reason,
        coalesce(r.title, cur.title),
        coalesce(r.description, cur.description),
        coalesce(r.category, cur.category),
        cur.tags,
        cur.attributes,
        coalesce(cast(r.image_urls as image_path_list), cur.image_urls),
        coalesce(r.kind, cur.kind),
        coalesce(r.status, cur.status),
        cur.condition,
        case
            when coalesce(r.kind, cur.kind) in ('free', 'trade') then null
            when r.price is null then cur.price
            else cast(row(r.price, coalesce((cur.price).currency, 'dkk')) as price)
        end,
        cur.budget,
        coalesce(r.price_negotiable, cur.price_negotiable),
        coalesce(r.quantity, cur.quantity),
        cur.delivery,
        case
            when r.lon is null or r.lat is null then cur.location
            else cast(st_setsrid(st_makepoint(r.lon, r.lat), 4326) as geography)
        end,
        cur.pickup_address,
        cur.pickup_radius,
        cur.visible_during,
        cur.pickup_windows,
        cur.relist_every,
        coalesce(r.status, cur.status) = 'removed'
    from cur
    join r on r.listing_id = cur.listing_id
    returning *
)
update listings_current c
set version = v.version,
    updated_at = v.created_at,
    title = v.title,
    description = v.description,
    category = v.category,
    image_urls = v.image_urls,
    kind = v.kind,
    status = v.status,
    price = v.price,
    price_negotiable = v.price_negotiable,
    quantity = v.quantity,
    location = v.location,
    is_deleted = v.is_deleted
from v
where c.listing_id = v.listing_id
"""

private const val INSERT_LISTING = """
with r as (
    select
        cast(? as uuid) as id,
        cast(? as uuid) as seller_id,
        cast(? as text) as title,
        cast(? as text) as description,
        cast(? as category_path) as category,
        cast(? as text[]) as tags,
        cast(? as text[]) as image_urls,
        cast(? as listing_kind) as kind,
        cast(? as listing_condition) as condition,
        cast(? as numeric) as price,
        cast(? as text) as currency,
        cast(? as boolean) as price_negotiable,
        cast(? as integer) as quantity,
        cast(cast(? as text[]) as delivery_option[]) as delivery,
        cast(? as float8) as lon,
        cast(? as float8) as lat,
        cast(? as text) as city,
        cast(? as text) as postal_code,
        cast(? as text) as country,
        cast(? as integer) as visible_days
), l as (
    insert into listings (id, seller_id)
    select id, seller_id from r
), v as (
    insert into listing_versions (
        listing_id,
        version,
        created_by,
        title,
        description,
        category,
        tags,
        image_urls,
        kind,
        status,
        condition,
        price,
        price_negotiable,
        quantity,
        delivery,
        location,
        pickup_address,
        visible_during
    )
    select
        r.id,
        1,
        r.seller_id,
        r.title,
        r.description,
        r.category,
        cast(r.tags as tag_list),
        r.image_urls,
        r.kind,
        'active',
        r.condition,
        case when r.price is null
            then null
            else cast(row(r.price, lower(r.currency)) as price)
        end,
        r.price_negotiable,
        r.quantity,
        r.delivery,
        cast(st_setsrid(st_makepoint(r.lon, r.lat), 4326) as geography),
        cast(row(null, r.postal_code, r.city, r.country) as postal_address),
        tstzrange(now(), now() + make_interval(days => r.visible_days))
    from r
    returning *
)
insert into listings_current (
    listing_id,
    seller_id,
    version,
    updated_at,
    title,
    description,
    category,
    tags,
    attributes,
    image_urls,
    kind,
    status,
    condition,
    price,
    budget,
    price_negotiable,
    quantity,
    delivery,
    location,
    pickup_address,
    pickup_radius,
    visible_during,
    pickup_windows,
    relist_every,
    is_deleted
)
select
    listing_id,
    created_by,
    version,
    created_at,
    title,
    description,
    category,
    tags,
    attributes,
    image_urls,
    kind,
    status,
    condition,
    price,
    budget,
    price_negotiable,
    quantity,
    delivery,
    location,
    pickup_address,
    pickup_radius,
    visible_during,
    pickup_windows,
    relist_every,
    is_deleted
from v
"""

fun main() {
    val database = CatalogDatabase(configuredDataSource())
    val port =
        System.getenv("PORT")?.toIntOrNull()
            ?: DEFAULT_PORT
    val server: Server =
        NettyServerBuilder
            .forPort(port)
            .addService(CatalogService(database))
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

class CatalogService(
    private val database: CatalogDatabase,
) : CatalogServiceGrpcKt.CatalogServiceCoroutineImplBase() {
    override suspend fun createListing(request: CreateListingRequest): Listing {
        val id = UUID.randomUUID()
        val sellerId = parseUuid(request.sellerId, "seller id")

        var description = ""
        if (request.hasDescription()) {
            description = request.description
        }
        var kind = "sale"
        if (request.hasKind()) {
            kind = request.kind
        }
        var currency = "dkk"
        if (request.hasCurrency()) {
            currency = request.currency
        }
        var quantity = 1
        if (request.hasQuantity()) {
            quantity = request.quantity
        }
        var delivery: List<String> = request.deliveryList
        if (delivery.isEmpty()) {
            delivery = listOf("pickup")
        }
        var country = "dk"
        if (request.hasCountry()) {
            country = request.country
        }
        var visibleDays = 30
        if (request.hasVisibleDays()) {
            visibleDays = request.visibleDays
        }

        database.transaction { connection ->
            connection.prepareStatement(INSERT_LISTING).use { statement ->
                statement.setObject(1, id)
                statement.setObject(2, sellerId)
                statement.setString(3, request.title)
                statement.setString(4, description)
                statement.setString(5, request.category)
                statement.setArray(6, textArray(request.tagsList, connection))
                statement.setArray(
                    7,
                    textArray(request.imageUrlsList, connection),
                )
                statement.setString(8, kind)
                setOptionalString(
                    statement,
                    9,
                    request.hasCondition(),
                    request.condition,
                )
                if (request.hasPrice()) {
                    statement.setBigDecimal(10, BigDecimal(request.price))
                } else {
                    statement.setBigDecimal(10, null)
                }
                statement.setString(11, currency)
                statement.setBoolean(12, request.negotiable)
                statement.setInt(13, quantity)
                statement.setArray(14, textArray(delivery, connection))
                statement.setDouble(15, request.lon)
                statement.setDouble(16, request.lat)
                statement.setString(17, request.city)
                setOptionalString(
                    statement,
                    18,
                    request.hasPostalCode(),
                    request.postalCode,
                )
                statement.setString(19, country)
                statement.setInt(20, visibleDays)
                statement.executeUpdate()
            }
        }

        val found =
            getListings(
                GetListingsRequest.newBuilder().addIds(id.toString()).build(),
            )
        return found.getListings(0)
    }

    override suspend fun editListing(request: EditListingRequest): Listing {
        val listingId = parseUuid(request.listingId, "listing id")
        val sellerId = parseUuid(request.sellerId, "seller id")
        val changed =
            database.transaction { connection ->
                connection.prepareStatement(EDIT_LISTING).use { statement ->
                    statement.setObject(1, listingId)
                    statement.setObject(2, sellerId)
                    statement.setLong(3, request.expectedVersion)
                    statement.setString(4, request.reason)
                    setOptionalString(
                        statement,
                        5,
                        request.hasTitle(),
                        request.title,
                    )
                    setOptionalString(
                        statement,
                        6,
                        request.hasDescription(),
                        request.description,
                    )
                    if (request.hasPrice()) {
                        statement.setBigDecimal(7, BigDecimal(request.price))
                    } else {
                        statement.setNull(7, Types.NUMERIC)
                    }
                    setOptionalString(
                        statement,
                        8,
                        request.hasKind(),
                        request.kind,
                    )
                    setOptionalString(
                        statement,
                        9,
                        request.hasCategory(),
                        request.category,
                    )
                    if (request.replaceImageUrls) {
                        statement.setArray(
                            10,
                            textArray(request.imageUrlsList, connection),
                        )
                    } else {
                        statement.setNull(10, Types.ARRAY)
                    }
                    if (request.hasLon()) {
                        statement.setDouble(11, request.lon)
                    } else {
                        statement.setNull(11, Types.DOUBLE)
                    }
                    if (request.hasLat()) {
                        statement.setDouble(12, request.lat)
                    } else {
                        statement.setNull(12, Types.DOUBLE)
                    }
                    if (request.hasQuantity()) {
                        statement.setInt(13, request.quantity)
                    } else {
                        statement.setNull(13, Types.INTEGER)
                    }
                    if (request.hasNegotiable()) {
                        statement.setBoolean(14, request.negotiable)
                    } else {
                        statement.setNull(14, Types.BOOLEAN)
                    }
                    setOptionalString(
                        statement,
                        15,
                        request.hasStatus(),
                        request.status,
                    )
                    statement.executeUpdate()
                }
            }
        if (changed == 0) {
            fail(Status.ABORTED, "Listing was changed by someone else")
        }

        val found =
            getListings(
                GetListingsRequest
                    .newBuilder()
                    .addIds(
                        listingId.toString(),
                    ).build(),
            )
        return found.getListings(0)
    }

    override suspend fun getListings(
        request: GetListingsRequest,
    ): GetListingsResponse =
        database.connection { connection ->
            val ids = request.idsList.map { parseUuid(it, "listing id") }
            val response = GetListingsResponse.newBuilder()
            connection
                .prepareStatement(
                    """
                    SELECT $LISTING_COLUMNS
                    FROM current_listings l
                    JOIN current_users u ON u.user_id = l.seller_id
                    WHERE l.listing_id = any(?)
                    """.trimIndent(),
                ).use { statement ->
                    statement.setArray(
                        1,
                        connection.createArrayOf("uuid", ids.toTypedArray()),
                    )
                    statement.executeQuery().use { resultSet ->
                        while (resultSet.next()) {
                            response.addListings(resultSet.toListing())
                        }
                    }
                }
            response.build()
        }

    override suspend fun searchListings(
        request: SearchListingsRequest,
    ): SearchListingsResponse =
        database.connection { connection ->
            val response = SearchListingsResponse.newBuilder()
            connection.prepareStatement(SEARCH_LISTINGS).use { statement ->
                statement.setDouble(1, request.lon)
                statement.setDouble(2, request.lat)
                setOptionalString(
                    statement,
                    3,
                    request.hasText() && request.text.isNotBlank(),
                    request.text,
                )
                setOptionalString(
                    statement,
                    4,
                    request.hasCategory(),
                    request.category,
                )
                setOptionalString(statement, 5, request.hasKind(), request.kind)
                if (request.categoriesCount > 0) {
                    statement.setArray(
                        6,
                        textArray(request.categoriesList, connection),
                    )
                } else {
                    statement.setNull(6, Types.ARRAY)
                }
                if (request.kindsCount > 0) {
                    statement.setArray(
                        7,
                        textArray(request.kindsList, connection),
                    )
                } else {
                    statement.setNull(7, Types.ARRAY)
                }
                if (request.hasMinPrice()) {
                    statement.setBigDecimal(8, BigDecimal(request.minPrice))
                } else {
                    statement.setNull(8, Types.NUMERIC)
                }
                if (request.hasMaxPrice()) {
                    statement.setBigDecimal(9, BigDecimal(request.maxPrice))
                } else {
                    statement.setNull(9, Types.NUMERIC)
                }
                if (request.hasSort()) {
                    statement.setString(10, request.sort)
                } else {
                    statement.setString(10, "relevance")
                }
                if (request.hasRadiusM()) {
                    statement.setInt(11, request.radiusM)
                } else {
                    statement.setNull(11, Types.INTEGER)
                }
                statement.setInt(12, request.limit)
                statement.setInt(13, request.offset)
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

    override suspend fun getListingHistory(
        request: GetListingHistoryRequest,
    ): GetListingHistoryResponse =
        database.connection { connection ->
            val listingId = parseUuid(request.listingId, "listing id")
            val response = GetListingHistoryResponse.newBuilder()
            connection
                .prepareStatement(
                    """
                    SELECT version, created_at, change_reason,
                           cast(status as text) as status, title,
                           (price).amount as price_amount
                    FROM listing_versions
                    WHERE listing_id = ?
                    ORDER BY version DESC
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, listingId)
                    statement.executeQuery().use { resultSet ->
                        while (resultSet.next()) {
                            val revision =
                                ListingRevision
                                    .newBuilder()
                                    .setVersion(resultSet.getLong("version"))
                                    .setCreatedAt(
                                        resultSet
                                            .getObject(
                                                "created_at",
                                                OffsetDateTime::class.java,
                                            ).toTimestamp(),
                                    ).setStatus(resultSet.getString("status"))
                                    .setTitle(resultSet.getString("title"))
                            val reason = resultSet.getString("change_reason")
                            if (reason != null) {
                                revision.setReason(reason)
                            }
                            val price = resultSet.getBigDecimal("price_amount")
                            if (price != null) {
                                revision.setPrice(price.toPlainString())
                            }
                            response.addRevisions(revision)
                        }
                    }
                }
            response.build()
        }

    override suspend fun getListingsBySeller(
        request: GetListingsBySellerRequest,
    ): GetListingsResponse =
        database.connection { connection ->
            val sellerId = parseUuid(request.sellerId, "seller id")
            val response = GetListingsResponse.newBuilder()
            connection
                .prepareStatement(
                    """
                    SELECT $LISTING_COLUMNS
                    FROM listings_current l
                    JOIN current_users u ON u.user_id = l.seller_id
                    WHERE l.seller_id = ?
                      AND NOT l.is_deleted
                    ORDER BY l.updated_at DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, sellerId)
                    statement.setInt(2, request.limit)
                    statement.setInt(3, request.offset)
                    statement.executeQuery().use { resultSet ->
                        while (resultSet.next()) {
                            response.addListings(resultSet.toListing())
                        }
                    }
                }
            response.build()
        }
}

class CatalogDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    suspend fun <T> connection(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) { dataSource.connection.use(block) }

    suspend fun <T> transaction(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.autoCommit = false
                try {
                    block(connection).also { connection.commit() }
                } catch (error: Throwable) {
                    connection.rollback()
                    throw error
                }
            }
        }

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

private fun ResultSet.toListing(): Listing {
    val listing =
        Listing
            .newBuilder()
            .setId(getObject("listing_id", UUID::class.java).toString())
            .setSellerId(getObject("seller_id", UUID::class.java).toString())
            .setSellerName(getString("seller_name"))
            .setVersion(getLong("version"))
            .setUpdatedAt(
                getObject(
                    "updated_at",
                    OffsetDateTime::class.java,
                ).toTimestamp(),
            ).setTitle(getString("title"))
            .setDescription(getString("description"))
            .setCategory(getString("category"))
            .addAllTags(strings("tags"))
            .addAllImageUrls(strings("image_urls"))
            .setKind(getString("kind"))
            .setStatus(getString("status"))
            .setNegotiable(getBoolean("price_negotiable"))
            .setQuantity(getInt("quantity"))
            .addAllDelivery(strings("delivery"))

    val condition = getString("condition")
    if (condition != null) {
        listing.setCondition(condition)
    }
    val price = getObject("price_amount", BigDecimal::class.java)
    if (price != null) {
        listing.setPrice(price.toPlainString())
    }
    val currency = getString("price_currency")
    if (currency != null) {
        listing.setCurrency(currency)
    }
    val lon = getDouble("lon")
    if (!wasNull()) {
        listing.setLon(lon)
    }
    val lat = getDouble("lat")
    if (!wasNull()) {
        listing.setLat(lat)
    }
    return listing.build()
}

private fun textArray(
    values: List<String>,
    connection: Connection,
) = connection.createArrayOf("text", values.toTypedArray())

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

private fun OffsetDateTime.toTimestamp(): Timestamp =
    Timestamp
        .newBuilder()
        .setSeconds(toEpochSecond())
        .setNanos(nano)
        .build()

private fun ResultSet.strings(column: String): List<String> {
    val array = getArray(column)
    if (array == null) {
        return emptyList()
    }
    val values = array.array as Array<*>
    return values.map { it.toString() }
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
