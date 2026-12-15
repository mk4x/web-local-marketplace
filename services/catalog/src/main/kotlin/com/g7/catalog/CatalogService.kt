package com.g7.catalog

import com.g7.catalog.v1.CatalogServiceGrpcKt
import com.g7.catalog.v1.GetListingsRequest
import com.g7.catalog.v1.GetListingsResponse
import com.g7.catalog.v1.Listing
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
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

private const val DEFAULT_PORT = 50052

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

internal class CatalogService(
    private val database: CatalogDatabase,
) : CatalogServiceGrpcKt.CatalogServiceCoroutineImplBase() {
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
}

internal class CatalogDatabase(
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
