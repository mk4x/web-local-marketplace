package com.g7.recommendations

import com.g7.catalog.v1.SearchListingsResponse
import com.g7.database.jooq.enums.ListingInteractionType
import com.g7.database.jooq.enums.ListingKind
import com.g7.db.types.CategoryPath
import com.g7.listing.toProto
import com.g7.listing.toSearchFilter
import com.g7.recommendation.ListingInteraction
import com.g7.recommendation.recommendedListings
import com.g7.recommendation.recordInteraction
import com.g7.recommendations.v1.RecommendationsServiceGrpcKt
import com.g7.recommendations.v1.RecommendedListingsRequest
import com.g7.recommendations.v1.RecordInteractionRequest
import com.g7.recommendations.v1.RecordInteractionResponse
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Status
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import java.util.UUID

private const val DEFAULT_PORT = 50054

fun main() {
    val dataSource =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = System.getenv("DB_URL")
                username = System.getenv("DB_USER")
                password = System.getenv("DB_PASSWORD")
            },
        )
    val database = RecommendationsDatabase(dataSource)
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val server =
        NettyServerBuilder
            .forPort(
                port,
            ).addService(RecommendationsService(database))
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

class RecommendationsDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    private val dsl = DSL.using(dataSource, SQLDialect.POSTGRES)

    suspend fun <T> query(block: DSLContext.() -> T): T =
        withContext(Dispatchers.IO) {
            dsl.block()
        }

    override fun close() = dataSource.close()
}

class RecommendationsService(
    private val database: RecommendationsDatabase,
) : RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineImplBase() {
    override suspend fun recordInteraction(
        request: RecordInteractionRequest,
    ): RecordInteractionResponse {
        database.query {
            recordInteraction(
                ListingInteraction(
                    userId = parseUuid(request.userId, "user id"),
                    type = ListingInteractionType.valueOf(request.type),
                    listingId =
                        request.listingId
                            .takeIf {
                                request.hasListingId()
                            }?.let { parseUuid(it, "listing id") },
                    text = request.text.takeIf { request.hasText() },
                    category =
                        request.category
                            .takeIf {
                                request.hasCategory()
                            }?.let(CategoryPath::parse),
                    kind =
                        request.kind.takeIf { request.hasKind() }?.let(
                            ListingKind::valueOf,
                        ),
                    minPrice =
                        request.minPrice
                            .takeIf { request.hasMinPrice() }
                            ?.toBigDecimal(),
                    maxPrice =
                        request.maxPrice
                            .takeIf { request.hasMaxPrice() }
                            ?.toBigDecimal(),
                ),
            )
        }
        return RecordInteractionResponse.getDefaultInstance()
    }

    override suspend fun recommendedListings(
        request: RecommendedListingsRequest,
    ): SearchListingsResponse =
        database.query {
            val hits =
                recommendedListings(
                    parseUuid(request.userId, "user id"),
                    request.filter.toSearchFilter(),
                )
            SearchListingsResponse
                .newBuilder()
                .addAllHits(
                    hits.map {
                        it.toProto()
                    },
                ).build()
        }
}

private fun parseUuid(
    value: String,
    label: String,
): UUID =
    try {
        UUID.fromString(value)
    } catch (error: IllegalArgumentException) {
        throw Status.INVALID_ARGUMENT
            .withDescription(
                "Invalid $label",
            ).withCause(error)
            .asException()
    }
