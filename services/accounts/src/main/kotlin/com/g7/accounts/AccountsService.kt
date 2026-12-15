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
import com.google.protobuf.Empty
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Types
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

internal class AccountsService(
    private val database: AccountsDatabase,
) : AccountsServiceGrpcKt.AccountsServiceCoroutineImplBase() {
    override suspend fun register(
        request: RegisterRequest,
    ): AuthenticatedAccount =
        database.transaction { connection ->
            validateRegistration(request)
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
                    statement.setString(2, request.email.trim())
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
                    locale,
                    home_location
                ) values (?, 1, ?, ?, ?,
                    case when ? is null or ? is null
                        then null
                        else cast(st_setsrid(st_makepoint(?, ?), 4326) as geography)
                    end)
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, userId)
                    statement.setString(2, request.email.trim())
                    statement.setString(
                        3,
                        request.displayName.ifBlank { request.username }.trim(),
                    )
                    statement.setString(4, request.locale.ifBlank { "da-dk" })
                    setLocation(statement, request)
                    statement.executeUpdate()
                }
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
                    statement.setObject(1, userId)
                    statement.setString(2, request.username.trim())
                    statement.setString(3, hashPassword(request.password))
                    statement.executeUpdate()
                }
            database.createSession(userId, connection)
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
            val response = GetUsersResponse.newBuilder()
            request.userIdsList.forEach {
                response.addUsers(profile(parseUuid(it), connection))
            }
            response.build()
        }

    override suspend fun updateProfile(
        request: UpdateProfileRequest,
    ): UserProfile =
        database.transaction { connection ->
            val userId =
                database.resolveSession(
                    request.sessionToken,
                    connection,
                )
            val currentEmail =
                connection
                    .prepareStatement(
                        """
                            SELECT email
                            FROM user_versions
                            WHERE user_id = ?
                            ORDER BY version DESC
                            LIMIT 1
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, userId)
                        statement.executeQuery().use { result ->
                            if (!result.next()) {
                                fail(Status.NOT_FOUND, "User was not found")
                            }
                            result.getString("email")
                        }
                    }
            val updated =
                connection
                    .prepareStatement(
                        """
                            WITH current AS (
                                SELECT v.*
                                FROM users u
                                JOIN user_versions v
                                    ON v.user_id = u.id
                                    AND v.version = u.current_version
                                WHERE u.id = ?
                                    AND u.current_version = ?
                                FOR UPDATE OF u
                            ),
                            inserted AS (
                                INSERT INTO user_versions (
                                    user_id,
                                    version,
                                    prev_version,
                                    created_by,
                                    email,
                                    display_name,
                                    phone,
                                    bio,
                                    avatar_url,
                                    locale,
                                    home_location,
                                    is_deleted
                                )
                                SELECT
                                    user_id,
                                    version + 1,
                                    version,
                                    user_id,
                                    ?,
                                    COALESCE(?, current.display_name),
                                    COALESCE(?, current.phone),
                                    COALESCE(?, current.bio),
                                    CASE
                                        WHEN ? THEN NULL
                                        ELSE COALESCE(?, current.avatar_url)
                                    END,
                                    current.locale,
                                    current.home_location,
                                    current.is_deleted
                                FROM current
                                RETURNING
                                    user_id,
                                    version
                            )
                            UPDATE users u
                            SET
                                current_version = inserted.version,
                                current_email = ?
                            FROM inserted
                            WHERE u.id = inserted.user_id
                            RETURNING u.id
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, userId)
                        statement.setLong(2, request.expectedVersion)
                        statement.setString(
                            3,
                            if (request.hasEmail()) {
                                request.email
                            } else {
                                currentEmail
                            },
                        )
                        setOptional(
                            statement,
                            4,
                            request.hasDisplayName(),
                            request.displayName,
                        )
                        setOptional(
                            statement,
                            5,
                            request.hasPhone(),
                            request.phone,
                        )
                        setOptional(statement, 6, request.hasBio(), request.bio)
                        statement.setBoolean(7, request.removeAvatar)
                        setOptional(
                            statement,
                            8,
                            request.hasAvatarUrl(),
                            request.avatarUrl,
                        )
                        statement.setString(
                            9,
                            if (request.hasEmail()) {
                                request.email
                            } else {
                                currentEmail
                            },
                        )
                        statement.executeQuery().use { result -> result.next() }
                    }
            if (!updated) {
                fail(
                    Status.ABORTED,
                    "Profile was changed by another request",
                )
            }
            profile(userId, connection)
        }

    override suspend fun changePassword(request: ChangePasswordRequest): Empty {
        database.transaction { connection ->
            val userId =
                database.resolveSession(
                    request.sessionToken,
                    connection,
                )
            val valid =
                connection
                    .prepareStatement(
                        """
                            select password_hash
                            from user_credentials
                            where user_id = ?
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

internal class AccountsDatabase(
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

private fun profile(
    userId: UUID,
    connection: Connection,
): UserProfile {
    connection
        .prepareStatement(
            """
                SELECT
                    user_id,
                    version,
                    email,
                    display_name,
                    bio,
                    avatar_url,
                    locale,
                    ST_X(home_location::geometry) AS longitude,
                    ST_Y(home_location::geometry) AS latitude
                FROM current_users
                WHERE user_id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { result ->
                if (!result.next()) fail(Status.NOT_FOUND, "User was not found")
                return UserProfile
                    .newBuilder()
                    .setId(
                        result
                            .getObject(
                                "user_id",
                                UUID::class.java,
                            ).toString(),
                    ).setEmail(result.getString("email"))
                    .setDisplayName(result.getString("display_name"))
                    .setBio(result.getString("bio") ?: "")
                    .setAvatarUrl(result.getString("avatar_url") ?: "")
                    .setLocale(result.getString("locale"))
                    .setVersion(result.getLong("version"))
                    .apply {
                        result.getDouble("longitude").let { longitude ->
                            if (!result.wasNull()) setLongitude(longitude)
                        }
                        result.getDouble("latitude").let { latitude ->
                            if (!result.wasNull()) setLatitude(latitude)
                        }
                    }.build()
            }
        }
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

private fun setLocation(
    statement: PreparedStatement,
    request: RegisterRequest,
) {
    if (request.hasLongitude() && request.hasLatitude()) {
        statement.setDouble(5, request.longitude)
        statement.setDouble(6, request.latitude)
        statement.setDouble(7, request.longitude)
        statement.setDouble(8, request.latitude)
    } else {
        repeat(4) { statement.setObject(5 + it, null) }
    }
}

private fun setOptional(
    statement: PreparedStatement,
    index: Int,
    present: Boolean,
    value: String,
) {
    if (present) {
        statement.setString(
            index,
            value,
        )
    } else {
        statement.setNull(index, Types.VARCHAR)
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

private fun hashPassword(password: String): String {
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
