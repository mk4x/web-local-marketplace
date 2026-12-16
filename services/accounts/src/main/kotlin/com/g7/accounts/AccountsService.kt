@file:Suppress(
    "LongMethod",
    "MagicNumber",
    "NestedBlockDepth",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package com.g7.accounts

import com.g7.accounts.v1.AccountsServiceGrpcKt
import com.g7.accounts.v1.AuthenticatePasswordRequest
import com.g7.accounts.v1.AuthenticatedAccount
import com.g7.accounts.v1.ChangePasswordRequest
import com.g7.accounts.v1.GetUserRequest
import com.g7.accounts.v1.GetUsersRequest
import com.g7.accounts.v1.GetUsersResponse
import com.g7.accounts.v1.RegisterRequest
import com.g7.accounts.v1.ResolveSessionRequest
import com.g7.accounts.v1.RevokeSessionRequest
import com.g7.accounts.v1.UpdateProfileRequest
import com.g7.accounts.v1.UpsertGoogleIdentityRequest
import com.g7.accounts.v1.UserProfile
import com.g7.db.StaleVersionException
import com.g7.db.types.EmailAddress
import com.g7.user.NewUser
import com.g7.user.ProfileEdit
import com.g7.user.createUserInTransaction
import com.g7.user.editProfileInTransaction
import com.g7.user.findUsers
import com.google.protobuf.Empty
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.postgresql.util.PSQLException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val DEFAULT_PORT = 50051
private const val PBKDF2_ITERATIONS = 600_000
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32
private const val MIN_PASSWORD_LENGTH = 8
private const val SESSION_BYTES = 32
private const val SESSION_DAYS = 30L
private const val GOOGLE_ISSUER = "https://accounts.google.com"

fun main() {
    val database = AccountsDatabase(configuredDataSource())
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val server: Server =
        NettyServerBuilder
            .forPort(port)
            .addService(AccountsService(database))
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

class AccountsService(
    private val database: AccountsDatabase,
) : AccountsServiceGrpcKt.AccountsServiceCoroutineImplBase() {
    override suspend fun register(
        request: RegisterRequest,
    ): AuthenticatedAccount =
        try {
            database.transaction { connection ->
                try {
                    validateRegistration(request)
                } catch (error: IllegalArgumentException) {
                    throw Status.INVALID_ARGUMENT
                        .withDescription(
                            error.message,
                        ).withCause(error)
                        .asException()
                }
                val user =
                    NewUser(
                        email = EmailAddress(request.email),
                        displayName =
                            request.displayName
                                .ifBlank { request.username }
                                .trim(),
                        locale = request.locale.ifBlank { "da-dk" },
                        lon =
                            request.longitude.takeIf {
                                request.hasLongitude() &&
                                    request.hasLatitude()
                            },
                        lat =
                            request.latitude.takeIf {
                                request.hasLongitude() &&
                                    request.hasLatitude()
                            },
                    )
                connection.dsl().createUserInTransaction(user)
                connection
                    .prepareStatement(
                        """
                        insert into user_credentials (
                            user_id,
                            username,
                            password_hash
                        ) values (?, ?, ?)
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, user.id)
                        statement.setString(2, request.username.trim())
                        statement.setString(3, hashPassword(request.password))
                        statement.executeUpdate()
                    }
                database.createSession(user.id, connection)
            }
        } catch (error: PSQLException) {
            registrationFailure(error)
        } catch (error: org.jooq.exception.DataAccessException) {
            registrationFailure(error.cause as? PSQLException ?: throw error)
        }

    override suspend fun authenticatePassword(
        request: AuthenticatePasswordRequest,
    ): AuthenticatedAccount =
        database.connection { connection ->
            val userId =
                connection
                    .prepareStatement(
                        """
                            select user_id, password_hash
                            from user_credentials
                            where username = ?
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setString(1, request.username.trim())
                        statement.executeQuery().use { result ->
                            if (!result.next() ||
                                !verifyPassword(
                                    request.password,
                                    result.getString("password_hash"),
                                )
                            ) {
                                fail(
                                    Status.UNAUTHENTICATED,
                                    "Invalid username or password",
                                )
                            }
                            result.getObject("user_id", UUID::class.java)
                        }
                    }
            database.createSession(userId, connection)
        }

    override suspend fun resolveSession(
        request: ResolveSessionRequest,
    ): AuthenticatedAccount =
        database.connection { connection ->
            val userId =
                database.resolveSession(
                    request.sessionToken,
                    connection,
                )
            AuthenticatedAccount
                .newBuilder()
                .setSessionToken(request.sessionToken)
                .setUser(profile(userId, connection))
                .build()
        }

    override suspend fun revokeSession(request: RevokeSessionRequest): Empty {
        database.connection { connection ->
            connection
                .prepareStatement(
                    """
                        update account_sessions set revoked_at = now()
                        where token_hash = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, hashToken(request.sessionToken))
                    statement.executeUpdate()
                }
        }
        return Empty.getDefaultInstance()
    }

    override suspend fun upsertGoogleIdentity(
        request: UpsertGoogleIdentityRequest,
    ): AuthenticatedAccount =
        database.transaction { connection ->
            connection.dsl().execute(
                "select pg_advisory_xact_lock(hashtext(?), hashtext(?))",
                GOOGLE_ISSUER,
                request.subject,
            )
            val existing =
                connection
                    .prepareStatement(
                        "select user_id from oauth_identities where issuer = ? and subject = ?",
                    ).use { statement ->
                        statement.setString(1, GOOGLE_ISSUER)
                        statement.setString(2, request.subject)
                        statement.executeQuery().use { result ->
                            if (result.next()) {
                                result.getObject(
                                    "user_id",
                                    UUID::class.java,
                                )
                            } else {
                                null
                            }
                        }
                    }
            val userId = existing ?: createGoogleUser(request, connection)
            connection
                .prepareStatement(
                    """
                        UPDATE oauth_identities
                        SET last_login_at = now(), email_at_login = ?
                        WHERE issuer = ? AND subject = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, request.email)
                    statement.setString(2, GOOGLE_ISSUER)
                    statement.setString(3, request.subject)
                    statement.executeUpdate()
                }
            database.createSession(userId, connection)
        }

    override suspend fun getUser(request: GetUserRequest): UserProfile =
        database.connection { connection ->
            profile(parseUuid(request.userId), connection)
        }

    override suspend fun getUsers(request: GetUsersRequest): GetUsersResponse =
        database.connection { connection ->
            GetUsersResponse
                .newBuilder()
                .addAllUsers(
                    profiles(request.userIdsList.map(::parseUuid), connection),
                ).build()
        }

    override suspend fun updateProfile(
        request: UpdateProfileRequest,
    ): UserProfile =
        database.transaction { connection ->
            val id = database.resolveSession(request.sessionToken, connection)
            val profile = profile(id, connection)
            if (profile.isGoogleUser &&
                (request.hasEmail() || request.hasPassword())
            ) {
                fail(
                    Status.PERMISSION_DENIED,
                    "Google account credentials cannot be changed",
                )
            }
            val edit =
                ProfileEdit(
                    userId = id,
                    expectedVersion = request.expectedVersion,
                    displayName =
                        request.displayName.takeIf {
                            request
                                .hasDisplayName()
                        },
                    phone = request.phone.takeIf { request.hasPhone() },
                    bio = request.bio.takeIf { request.hasBio() },
                    avatarUrl =
                        request.avatarUrl.takeIf {
                            request
                                .hasAvatarUrl()
                        },
                    removeAvatar = request.removeAvatar,
                    email = request.email.takeIf { request.hasEmail() },
                    locale = request.locale.takeIf { request.hasLocale() },
                    lon = request.longitude.takeIf { request.hasLongitude() },
                    lat = request.latitude.takeIf { request.hasLatitude() },
                    clearLocation = request.clearLocation,
                )
            try {
                connection.dsl().editProfileInTransaction(edit)
            } catch (error: StaleVersionException) {
                throw Status.ABORTED
                    .withDescription(
                        error.message,
                    ).withCause(error)
                    .asException()
            }
            if (request.hasPassword()) {
                requirePassword(request.password)
                connection.dsl().execute(
                    "update user_credentials set password_hash = ? where user_id = ?",
                    hashPassword(request.password),
                    id,
                )
            }
            profile(id, connection)
        }

    override suspend fun changePassword(request: ChangePasswordRequest): Empty {
        database.transaction { connection ->
            val userId =
                database.resolveSession(
                    request.sessionToken,
                    connection,
                )
            if (profile(userId, connection).isGoogleUser) {
                fail(
                    Status.PERMISSION_DENIED,
                    "Google account credentials cannot be changed",
                )
            }
            val valid =
                connection
                    .prepareStatement(
                        """
                            select password_hash
                            from user_credentials
                            where user_id = ?
                            for update
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, userId)
                        statement.executeQuery().use { result ->
                            result.next() &&
                                verifyPassword(
                                    request.currentPassword,
                                    result.getString(1),
                                )
                        }
                    }
            if (!valid) {
                fail(
                    Status.UNAUTHENTICATED,
                    "Current password is incorrect",
                )
            }
            requirePassword(request.newPassword)
            connection
                .prepareStatement(
                    """
                        update user_credentials set password_hash = ?
                        where user_id = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, hashPassword(request.newPassword))
                    statement.setObject(2, userId)
                    statement.executeUpdate()
                }
        }
        return Empty.getDefaultInstance()
    }
}

class AccountsDatabase(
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

    fun createSession(
        userId: UUID,
        connection: Connection,
    ): AuthenticatedAccount {
        val token = newToken()
        connection
            .prepareStatement(
                """
                    insert into account_sessions (
                        token_hash,
                        user_id,
                        expires_at
                    ) values (?, ?, ?)
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, hashToken(token))
                statement.setObject(2, userId)
                statement.setObject(
                    3,
                    OffsetDateTime.now(ZoneOffset.UTC).plusDays(SESSION_DAYS),
                )
                statement.executeUpdate()
            }
        return AuthenticatedAccount
            .newBuilder()
            .setSessionToken(token)
            .setUser(profile(userId, connection))
            .build()
    }

    fun resolveSession(
        token: String,
        connection: Connection,
    ): UUID =
        connection
            .prepareStatement(
                """
                    SELECT user_id
                    FROM account_sessions
                    WHERE token_hash = ?
                        AND revoked_at IS NULL
                        AND expires_at > now()
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, hashToken(token))
                statement.executeQuery().use { result ->
                    if (!result.next()) {
                        fail(
                            Status.UNAUTHENTICATED,
                            "Session is invalid or expired",
                        )
                    }
                    result.getObject("user_id", UUID::class.java)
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

private fun createGoogleUser(
    request: UpsertGoogleIdentityRequest,
    connection: Connection,
): UUID {
    val userId = UUID.randomUUID()
    connection
        .prepareStatement(
            """
                insert into users (
                    id,
                    current_version,
                    current_email
                ) values (?, 1, ?)
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, userId)
            statement.setString(2, request.email)
            statement.executeUpdate()
        }
    connection
        .prepareStatement(
            """
                insert into user_versions (
                    user_id,
                    version,
                    email,
                    display_name,
                    locale
                ) values (?, 1, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, userId)
            statement.setString(2, request.email)
            statement.setString(
                3,
                request.displayName.ifBlank {
                    request.email.substringBefore('@')
                },
            )
            statement.setString(4, request.locale.ifBlank { "da-dk" })
            statement.executeUpdate()
        }
    connection
        .prepareStatement(
            "insert into oauth_identities (issuer, subject, user_id, email_at_login) values (?, ?, ?, ?)",
        ).use { statement ->
            statement.setString(1, GOOGLE_ISSUER)
            statement.setString(2, request.subject)
            statement.setObject(3, userId)
            statement.setString(4, request.email)
            statement.executeUpdate()
        }
    return userId
}

private fun Connection.dsl() = DSL.using(this, SQLDialect.POSTGRES)

private fun profile(
    userId: UUID,
    connection: Connection,
): UserProfile =
    profiles(listOf(userId), connection).singleOrNull()
        ?: fail(Status.NOT_FOUND, "User was not found")

private fun profiles(
    ids: List<UUID>,
    connection: Connection,
): List<UserProfile> {
    if (ids.isEmpty()) return emptyList()
    val dsl = connection.dsl()
    val users = dsl.findUsers(ids)
    return users.map { user ->
        UserProfile
            .newBuilder()
            .setId(user.id.toString())
            .setEmail(user.email.address)
            .setDisplayName(user.displayName)
            .setLocale(user.locale)
            .setVersion(user.version)
            .setIsGoogleUser(user.isGoogleUser)
            .apply {
                user.phone?.let(::setPhone)
                user.bio?.let(::setBio)
                user.avatarUrl?.let(::setAvatarUrl)
                user.lon?.let(::setLongitude)
                user.lat?.let(::setLatitude)
            }.build()
    }
}

private fun registrationFailure(error: PSQLException): Nothing {
    if (error.sqlState != "23505") throw error
    val message =
        when (error.serverErrorMessage?.constraint) {
            "users_current_email_key" -> "Email is already in use"
            "user_credentials_username_key" -> "Username is already in use"
            else -> "Email or username is already in use"
        }
    fail(Status.ALREADY_EXISTS, message)
}

private fun validateRegistration(request: RegisterRequest) {
    require(request.email.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
        "Email is invalid"
    }
    require(
        request.username.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}")),
    ) {
        "Username is invalid"
    }
    requirePassword(request.password)
}

private fun requirePassword(password: String) {
    require(password.length >= MIN_PASSWORD_LENGTH) {
        "Password is too short (minimum 8 characters)"
    }
}

private fun parseUuid(value: String): UUID =
    runCatching {
        UUID.fromString(value)
    }.getOrElse { fail(Status.INVALID_ARGUMENT, "Invalid user id") }

private fun fail(
    status: Status,
    message: String,
): Nothing = throw StatusException(status.withDescription(message))

private val secureRandom = SecureRandom()

fun hashPassword(password: String): String {
    val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
    val hash =
        SecretKeyFactory
            .getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(
                PBEKeySpec(
                    password.toCharArray(),
                    salt,
                    PBKDF2_ITERATIONS,
                    HASH_BYTES * 8,
                ),
            ).encoded
    val encoder = Base64.getUrlEncoder().withoutPadding()
    return "pbkdf2-sha256$$PBKDF2_ITERATIONS$${
        encoder.encodeToString(
            salt,
        )
    }$${encoder.encodeToString(hash)}"
}

private fun verifyPassword(
    password: String,
    stored: String,
): Boolean =
    runCatching {
        val parts = stored.split('$')
        require(parts.size == 4 && parts[0] == "pbkdf2-sha256")
        val salt = Base64.getUrlDecoder().decode(parts[2])
        val expected = Base64.getUrlDecoder().decode(parts[3])
        val actual =
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(
                    PBEKeySpec(
                        password.toCharArray(),
                        salt,
                        parts[1].toInt(),
                        expected.size * 8,
                    ),
                ).encoded
        MessageDigest.isEqual(actual, expected)
    }.getOrDefault(false)

private fun newToken(): String =
    ByteArray(SESSION_BYTES)
        .also(secureRandom::nextBytes)
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

private fun hashToken(token: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest
            .getInstance(
                "SHA-256",
            ).digest(token.toByteArray(StandardCharsets.UTF_8)),
    )
