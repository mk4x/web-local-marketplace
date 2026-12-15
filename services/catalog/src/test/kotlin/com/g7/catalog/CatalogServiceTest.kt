package com.g7.catalog

import com.g7.catalog.v1.CreateListingRequest
import com.g7.catalog.v1.GetListingsBySellerRequest
import com.g7.catalog.v1.GetListingsRequest
import com.g7.catalog.v1.SearchListingsRequest
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val databaseContainer =
    PostgreSQLContainer(
        DockerImageName
            .parse("postgis/postgis:16-3.7-alpine")
            .asCompatibleSubstituteFor("postgres"),
    ).apply { start() }

class CatalogServiceTest {
    private lateinit var database: CatalogDatabase
    private lateinit var service: CatalogService

    @BeforeTest
    fun setUp() {
        val dataSource = testDataSource()
        Flyway
            .configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .load()
            .migrate()

        dataSource.connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("truncate users, listings cascade")
            }
        }

        database = CatalogDatabase(dataSource)
        service = CatalogService(database)
    }

    @AfterTest
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun `unknown ids give no listings`() {
        val response =
            call {
                service.getListings(
                    GetListingsRequest
                        .newBuilder()
                        .addIds(UUID.randomUUID().toString())
                        .build(),
                )
            }

        assertEquals(0, response.listingsCount)
    }

    @Test
    fun `invalid id is rejected`() {
        val error =
            assertFailsWith<StatusException> {
                call {
                    service.getListings(
                        GetListingsRequest
                            .newBuilder()
                            .addIds("not-a-uuid")
                            .build(),
                    )
                }
            }

        assertEquals(Status.Code.INVALID_ARGUMENT, error.status.code)
        assertEquals("Invalid listing id", error.status.description)
    }

    @Test
    fun `created listing can be fetched by id`() {
        val sellerId = createUser("anna@example.com", "Anna")

        val created =
            call {
                service.createListing(
                    CreateListingRequest
                        .newBuilder()
                        .setSellerId(sellerId.toString())
                        .setTitle("Blue sofa")
                        .setCategory("furniture")
                        .setLon(10.39)
                        .setLat(55.40)
                        .setCity("Odense")
                        .setPrice("250.00")
                        .addTags("sofa")
                        .build(),
                )
            }
        val response =
            call {
                service.getListings(
                    GetListingsRequest
                        .newBuilder()
                        .addIds(created.id)
                        .build(),
                )
            }
        val listing = response.getListings(0)

        assertEquals(1, response.listingsCount)
        assertEquals("Blue sofa", listing.title)
        assertEquals("Anna", listing.sellerName)
        assertEquals(sellerId.toString(), listing.sellerId)
        assertEquals("furniture", listing.category)
        assertEquals("sale", listing.kind)
        assertEquals("active", listing.status)
        assertEquals("250.00", listing.price)
        assertEquals("dkk", listing.currency)
        assertEquals(1, listing.quantity)
        assertEquals(listOf("sofa"), listing.tagsList)
        assertEquals(listOf("pickup"), listing.deliveryList)
    }

    @Test
    fun `listings by seller only gives that sellers listings`() {
        val anna = createUser("anna@example.com", "Anna")
        val bo = createUser("bo@example.com", "Bo")
        call {
            service.createListing(
                CreateListingRequest
                    .newBuilder()
                    .setSellerId(anna.toString())
                    .setTitle("Blue sofa")
                    .setCategory("furniture")
                    .setLon(10.39)
                    .setLat(55.40)
                    .setCity("Odense")
                    .build(),
            )
        }
        call {
            service.createListing(
                CreateListingRequest
                    .newBuilder()
                    .setSellerId(bo.toString())
                    .setTitle("Red chair")
                    .setCategory("furniture")
                    .setLon(10.39)
                    .setLat(55.40)
                    .setCity("Odense")
                    .build(),
            )
        }

        val response =
            call {
                service.getListingsBySeller(
                    GetListingsBySellerRequest
                        .newBuilder()
                        .setSellerId(anna.toString())
                        .setLimit(30)
                        .build(),
                )
            }

        assertEquals(1, response.listingsCount)
        assertEquals("Blue sofa", response.getListings(0).title)
    }

    @Test
    fun `search finds listings by text`() {
        val anna = createUser("anna@example.com", "Anna")
        call {
            service.createListing(
                CreateListingRequest
                    .newBuilder()
                    .setSellerId(anna.toString())
                    .setTitle("Blue sofa")
                    .setCategory("furniture")
                    .setLon(10.39)
                    .setLat(55.40)
                    .setCity("Odense")
                    .setPrice("250.00")
                    .build(),
            )
        }
        call {
            service.createListing(
                CreateListingRequest
                    .newBuilder()
                    .setSellerId(anna.toString())
                    .setTitle("Red chair")
                    .setCategory("furniture")
                    .setLon(10.39)
                    .setLat(55.40)
                    .setCity("Odense")
                    .build(),
            )
        }

        val response =
            call {
                service.searchListings(
                    SearchListingsRequest
                        .newBuilder()
                        .setLon(10.39)
                        .setLat(55.40)
                        .setText("sofa")
                        .setLimit(30)
                        .build(),
                )
            }

        assertEquals(1, response.hitsCount)
        assertEquals("Blue sofa", response.getHits(0).title)
        assertEquals("250.00", response.getHits(0).price)
    }

    private fun createUser(
        email: String,
        name: String,
    ): UUID {
        val id = UUID.randomUUID()
        call {
            database.transaction { connection ->
                connection
                    .prepareStatement(
                        "insert into users (id, current_version, current_email) values (?, 1, ?)",
                    ).use { statement ->
                        statement.setObject(1, id)
                        statement.setString(2, email)
                        statement.executeUpdate()
                    }
                connection
                    .prepareStatement(
                        "insert into user_versions (user_id, version, email, display_name) values (?, 1, ?, ?)",
                    ).use { statement ->
                        statement.setObject(1, id)
                        statement.setString(2, email)
                        statement.setString(3, name)
                        statement.executeUpdate()
                    }
            }
        }
        return id
    }

    private fun testDataSource() =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = databaseContainer.jdbcUrl
                username = databaseContainer.username
                password = databaseContainer.password
            },
        )

    private fun <T> call(block: suspend () -> T): T = runBlocking { block() }
}
