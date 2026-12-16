package com.g7.catalog

import com.g7.catalog.v1.CatalogServiceGrpcKt
import com.g7.catalog.v1.Category
import com.g7.catalog.v1.CreateListingRequest
import com.g7.catalog.v1.EditListingRequest
import com.g7.catalog.v1.GetCategoriesResponse
import com.g7.catalog.v1.GetListingHistoryRequest
import com.g7.catalog.v1.GetListingHistoryResponse
import com.g7.catalog.v1.GetListingsBySellerRequest
import com.g7.catalog.v1.GetListingsRequest
import com.g7.catalog.v1.GetListingsResponse
import com.g7.catalog.v1.Listing
import com.g7.catalog.v1.SearchListingsRequest
import com.g7.catalog.v1.SearchListingsResponse
import com.g7.category.categories
import com.g7.db.StaleVersionException
import com.g7.listing.SellerListingsFilter
import com.g7.listing.createListings
import com.g7.listing.editListings
import com.g7.listing.editedListing
import com.g7.listing.findListings
import com.g7.listing.listingHistory
import com.g7.listing.listingsBySeller
import com.g7.listing.searchListings
import com.g7.listing.toListingEdit
import com.g7.listing.toNewListing
import com.g7.listing.toProto
import com.g7.listing.toSearchFilter
import com.google.protobuf.Empty
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import java.util.UUID

private const val DEFAULT_PORT = 50052

fun main() {
    val dataSource =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = System.getenv("DB_URL")
                username = System.getenv("DB_USER")
                password = System.getenv("DB_PASSWORD")
            },
        )
    val database = CatalogDatabase(dataSource)
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val server =
        NettyServerBuilder
            .forPort(
                port,
            ).addService(CatalogService(database))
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

class CatalogDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    private val dsl = DSL.using(dataSource, SQLDialect.POSTGRES)

    suspend fun <T> query(block: DSLContext.() -> T): T =
        withContext(Dispatchers.IO) {
            dsl.block()
        }

    override fun close() = dataSource.close()
}

class CatalogService(
    private val database: CatalogDatabase,
) : CatalogServiceGrpcKt.CatalogServiceCoroutineImplBase() {
    override suspend fun getCategories(request: Empty): GetCategoriesResponse =
        database.query {
            GetCategoriesResponse
                .newBuilder()
                .addAllCategories(
                    categories().map {
                        Category
                            .newBuilder()
                            .setPath(
                                it.path,
                            ).setLabel(it.label)
                            .build()
                    },
                ).build()
        }

    override suspend fun createListing(request: CreateListingRequest): Listing =
        database.query {
            val listing =
                request.toNewListing(
                    parseUuid(request.sellerId, "seller id"),
                )
            transactionResult { tx ->
                tx.dsl().createListings(listOf(listing))
                tx.dsl().editedListing(listing.id).toProto()
            }
        }

    override suspend fun editListing(request: EditListingRequest): Listing =
        database.query {
            val edit =
                request.toListingEdit(
                    parseUuid(request.listingId, "listing id"),
                    parseUuid(request.sellerId, "seller id"),
                )
            try {
                transactionResult { tx ->
                    tx.dsl().editListings(listOf(edit))
                    tx.dsl().editedListing(edit.listingId).toProto()
                }
            } catch (error: StaleVersionException) {
                val current =
                    findListings(
                        listOf(edit.listingId),
                    ).singleOrNull()
                if (current?.sellerId != edit.sellerId) {
                    throw Status.PERMISSION_DENIED
                        .withCause(
                            error,
                        ).asException()
                }
                throw Status.ABORTED
                    .withDescription(
                        error.message,
                    ).withCause(error)
                    .asException()
            }
        }

    override suspend fun getListings(
        request: GetListingsRequest,
    ): GetListingsResponse =
        database.query {
            val ids = request.idsList.map { parseUuid(it, "listing id") }
            GetListingsResponse
                .newBuilder()
                .addAllListings(
                    findListings(
                        ids,
                    ).map {
                        it.toProto()
                    },
                ).build()
        }

    override suspend fun getListingsBySeller(
        request: GetListingsBySellerRequest,
    ): GetListingsResponse =
        database.query {
            val filter =
                SellerListingsFilter(
                    parseUuid(request.sellerId, "seller id"),
                    request.limit,
                    request.offset,
                )
            GetListingsResponse
                .newBuilder()
                .addAllListings(
                    listingsBySeller(
                        filter,
                    ).map {
                        it.toProto()
                    },
                ).build()
        }

    override suspend fun getListingHistory(
        request: GetListingHistoryRequest,
    ): GetListingHistoryResponse =
        database.query {
            val id = parseUuid(request.listingId, "listing id")
            GetListingHistoryResponse
                .newBuilder()
                .addAllRevisions(
                    listingHistory(
                        id,
                    ).map {
                        it.toProto()
                    },
                ).build()
        }

    override suspend fun searchListings(
        request: SearchListingsRequest,
    ): SearchListingsResponse =
        database.query {
            SearchListingsResponse
                .newBuilder()
                .addAllHits(
                    searchListings(
                        request.toSearchFilter(),
                    ).map {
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
        throw StatusException(
            Status.INVALID_ARGUMENT
                .withDescription(
                    "Invalid $label",
                ).withCause(error),
        )
    }
