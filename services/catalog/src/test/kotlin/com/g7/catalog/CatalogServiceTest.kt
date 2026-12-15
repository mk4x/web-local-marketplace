package com.g7.catalog

import com.g7.catalog.v1.GetListingsRequest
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
