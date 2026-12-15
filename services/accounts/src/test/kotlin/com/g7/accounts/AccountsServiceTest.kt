package com.g7.accounts

import com.g7.accounts.v1.AuthenticatePasswordRequest
import com.g7.accounts.v1.ChangePasswordRequest
import com.g7.accounts.v1.RegisterRequest
import com.g7.accounts.v1.ResolveSessionRequest
import com.g7.accounts.v1.RevokeSessionRequest
import com.g7.accounts.v1.UpdateProfileRequest
import com.g7.accounts.v1.UpsertGoogleIdentityRequest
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
import kotlin.test.assertNotEquals

private val databaseContainer =
    PostgreSQLContainer(
        DockerImageName
            .parse("postgis/postgis:16-3.7-alpine")
            .asCompatibleSubstituteFor("postgres"),
    ).apply { start() }

class AccountsServiceTest {
    private lateinit var database: AccountsDatabase
    private lateinit var service: AccountsService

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
                statement.execute("truncate users cascade")
            }
        }
        database = AccountsDatabase(dataSource)
        service = AccountsService(database)
    }

    @AfterTest
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun `registration authenticates and resolves a durable session`() {
        val registered = call { service.register(registerRequest()) }

        assertEquals("anna@example.com", registered.user.email)
        assertEquals("Anna", registered.user.displayName)
        assertEquals(1, registered.user.version)
        assertEquals(10.39, registered.user.longitude, 1e-9)
        assertEquals(55.40, registered.user.latitude, 1e-9)

        val resolved =
            call {
                service.resolveSession(
                    ResolveSessionRequest
                        .newBuilder()
                        .setSessionToken(registered.sessionToken)
                        .build(),
                )
            }
        assertEquals(registered.user.id, resolved.user.id)
        assertEquals(registered.sessionToken, resolved.sessionToken)

        val authenticated =
            call {
                service.authenticatePassword(
                    AuthenticatePasswordRequest
                        .newBuilder()
                        .setUsername("anna")
                        .setPassword("password123")
                        .build(),
                )
            }
        assertEquals(registered.user.id, authenticated.user.id)
        assertNotEquals(registered.sessionToken, authenticated.sessionToken)
    }

    @Test
    fun `invalid credentials and revoked sessions are rejected`() {
        val registered = call { service.register(registerRequest()) }

        val badPassword =
            assertFailsWith<StatusException> {
                call {
                    service.authenticatePassword(
                        AuthenticatePasswordRequest
                            .newBuilder()
                            .setUsername("anna")
                            .setPassword("wrongpass")
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.UNAUTHENTICATED, badPassword.status.code)

        call {
            service.revokeSession(
                RevokeSessionRequest
                    .newBuilder()
                    .setSessionToken(registered.sessionToken)
                    .build(),
            )
        }
        val revoked =
            assertFailsWith<StatusException> {
                call {
                    service.resolveSession(
                        ResolveSessionRequest
                            .newBuilder()
                            .setSessionToken(registered.sessionToken)
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.UNAUTHENTICATED, revoked.status.code)
    }

    @Test
    fun `profile and password changes require the session`() {
        val registered = call { service.register(registerRequest()) }
        val updated =
            call {
                service.updateProfile(
                    UpdateProfileRequest
                        .newBuilder()
                        .setSessionToken(registered.sessionToken)
                        .setExpectedVersion(1)
                        .setEmail("anna@example.com")
                        .setDisplayName("Anna B")
                        .setBio("Fan of bicycles")
                        .build(),
                )
            }
        assertEquals("Anna B", updated.displayName)
        assertEquals("Fan of bicycles", updated.bio)
        assertEquals(2, updated.version)

        call {
            service.changePassword(
                ChangePasswordRequest
                    .newBuilder()
                    .setSessionToken(registered.sessionToken)
                    .setCurrentPassword("password123")
                    .setNewPassword("newpassword123")
                    .build(),
            )
        }
        val authenticated =
            call {
                service.authenticatePassword(
                    AuthenticatePasswordRequest
                        .newBuilder()
                        .setUsername("anna")
                        .setPassword("newpassword123")
                        .build(),
                )
            }
        assertEquals(registered.user.id, authenticated.user.id)
    }

    @Test
    fun `google identity upsert is stable across logins`() {
        val subject = "google-${UUID.randomUUID()}"
        val request =
            UpsertGoogleIdentityRequest
                .newBuilder()
                .setSubject(subject)
                .setEmail("google@example.com")
                .setDisplayName("Google User")
                .build()

        val first = call { service.upsertGoogleIdentity(request) }
        val second =
            call {
                service.upsertGoogleIdentity(
                    request.toBuilder().setEmail("updated@example.com").build(),
                )
            }
        assertEquals(first.user.id, second.user.id)
        assertEquals("google@example.com", second.user.email)
    }

    @Test
    fun `registration validates email username and password`() {
        val invalidEmail =
            assertFailsWith<IllegalArgumentException> {
                call {
                    service.register(
                        registerRequest()
                            .toBuilder()
                            .setEmail("invalid")
                            .build(),
                    )
                }
            }
        assertEquals("Email is invalid", invalidEmail.message)

        assertFailsWith<IllegalArgumentException> {
            call {
                service.register(
                    registerRequest().toBuilder().setUsername("ab").build(),
                )
            }
        }
        assertFailsWith<IllegalArgumentException> {
            call {
                service.register(
                    registerRequest().toBuilder().setPassword("short").build(),
                )
            }
        }
    }

    private fun registerRequest() =
        RegisterRequest
            .newBuilder()
            .setEmail("anna@example.com")
            .setUsername("anna")
            .setPassword("password123")
            .setDisplayName("Anna")
            .setLocale("da-dk")
            .setLongitude(10.39)
            .setLatitude(55.40)
            .build()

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
