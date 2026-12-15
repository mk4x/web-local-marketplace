@file:Suppress("MagicNumber")

package com.g7.recommendations

import com.g7.recommendations.v1.RecommendationsServiceGrpcKt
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
