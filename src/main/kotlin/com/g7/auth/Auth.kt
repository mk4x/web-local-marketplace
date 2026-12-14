@file:Suppress("TooManyFunctions")

package com.g7.auth

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.g7.user.UserProfile
import com.g7.user.findUsers
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.OAuthAccessTokenResponse
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import kotlinx.serialization.Serializable
import org.jooq.DSLContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Timestamp
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val GOOGLE_ISSUER = "https://accounts.google.com"
private const val GOOGLE_USERINFO =
    "https://openidconnect.googleapis.com/v1/userinfo"
private const val SESSION_DURATION_DAYS = 30L
private const val SESSION_TOKEN_BYTES = 32

@Serializable
data class Session(
    val token: String,
)

data class AppPrincipal(
    val userId: UUID,
)

data class Registration(
    val email: String,
    val username: String,
    val password: String,
)

data class Login(
    val username: String,
    val password: String,
)

data class AuthResult(
    val userId: UUID,
)

// We should properly use the fields like `given_name`, but whatever for now
@JsonIgnoreProperties(ignoreUnknown = true)
data class GoogleUser(
    val sub: String,
    val email: String,
    val name: String?,
    val picture: String? = null,
)

private val httpClient =
    HttpClient(CIO) {
        install(ContentNegotiation) {
            jackson()
        }
    }

suspend fun googleUser(token: OAuthAccessTokenResponse.OAuth2): GoogleUser =
    httpClient
        .get(GOOGLE_USERINFO) {
            header(HttpHeaders.Authorization, "Bearer ${token.accessToken}")
        }.body()

fun ApplicationCall.appPrincipal(db: DSLContext): AppPrincipal? =
    sessions.get<Session>()?.let { session ->
        db
            .fetchOptional(
                """
                select user_id from account_sessions
                where token_hash = ? and revoked_at is null and expires_at > now()
                """.trimIndent(),
                hashSessionToken(session.token),
            ).orElse(null)
            ?.get(0, UUID::class.java)
            ?.let(::AppPrincipal)
    }

fun DSLContext.createSession(userId: UUID): Session {
    val token = newSessionToken()
    execute(
        "insert into account_sessions (token_hash, user_id, expires_at) values (?, ?, ?)",
        hashSessionToken(token),
        userId,
        Timestamp.from(
            OffsetDateTime
                .now(ZoneOffset.UTC)
                .plusDays(SESSION_DURATION_DAYS)
                .toInstant(),
        ),
    )
    return Session(token)
}

fun DSLContext.revokeSession(session: Session?) {
    if (session == null) return
    execute(
        "update account_sessions set revoked_at = now() where token_hash = ?",
        hashSessionToken(session.token),
    )
}

private val sessionRandom = SecureRandom()

private fun newSessionToken(): String =
    ByteArray(SESSION_TOKEN_BYTES).also(sessionRandom::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }

private fun hashSessionToken(token: String): String =
    Base64
        .getUrlEncoder()
        .withoutPadding()
        .encodeToString(
            MessageDigest
                .getInstance("SHA-256")
                .digest(token.toByteArray(Charsets.UTF_8)),
        )

private const val PBKDF2_ITERATIONS = 600_000
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32
private const val BITS_PER_BYTE = 8
private const val HASH_PARTS = 4
private const val SALT_PART = 2
private const val HASH_PART = 3
private const val MIN_PASSWORD_LENGTH = 8
private val secureRandom = SecureRandom()

fun hashPassword(password: String): String {
    val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
    val spec =
        PBEKeySpec(
            password.toCharArray(),
            salt,
            PBKDF2_ITERATIONS,
            HASH_BYTES * BITS_PER_BYTE,
        )
    val hash =
        SecretKeyFactory
            .getInstance(
                "PBKDF2WithHmacSHA256",
            ).generateSecret(spec)
            .encoded
    val encoder = Base64.getUrlEncoder().withoutPadding()
    return $$"""pbkdf2-sha256$$$PBKDF2_ITERATIONS$$${
        encoder.encodeToString(
            salt,
        )
    }$$${encoder.encodeToString(hash)}"""
}

private fun verifyPassword(
    password: String,
    stored: String,
): Boolean =
    runCatching {
        val parts = stored.split('$')
        require(parts.size == HASH_PARTS && parts[0] == "pbkdf2-sha256")
        val iterations = parts[1].toInt()
        val salt = Base64.getUrlDecoder().decode(parts[SALT_PART])
        val expected = Base64.getUrlDecoder().decode(parts[HASH_PART])
        val actual =
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(
                    PBEKeySpec(
                        password.toCharArray(),
                        salt,
                        iterations,
                        expected.size * BITS_PER_BYTE,
                    ),
                ).encoded
        MessageDigest.isEqual(actual, expected)
    }.getOrDefault(false)

fun DSLContext.registerUser(input: Registration): AuthResult {
    require(input.email.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
        "Email is invalid"
    }
    require(input.username.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}"))) {
        "Username is invalid"
    }
    require(input.password.length >= MIN_PASSWORD_LENGTH) {
        "Password is too short (minimum 8 characters)"
    }
    val id = UUID.randomUUID()
    transaction { tx ->
        tx.dsl().execute(
            """
                insert into users (
                    id,
                    current_version,
                    current_email
                ) values (?, 1, ?)
            """.trimIndent(),
            id,
            input.email.trim(),
        )
        tx.dsl().execute(
            """
                insert into user_versions (
                    user_id,
                    version,
                    email,
                    display_name
                ) values (?, 1, ?, ?)
            """.trimIndent(),
            id,
            input.email.trim(),
            input.username.trim(),
        )
        tx.dsl().execute(
            """
                insert into user_credentials (
                    user_id,
                    username,
                    password_hash
                ) values (?, ?, ?)
            """.trimIndent(),
            id,
            input.username.trim(),
            hashPassword(input.password),
        )
    }
    return AuthResult(id)
}

fun DSLContext.loginUser(input: Login): AuthResult? {
    val row =
        fetchOptional(
            """
                select user_id, username, password_hash from user_credentials
                where username = ?
            """.trimIndent(),
            input.username.trim(),
        ).orElse(null) ?: return null
    val userId = row.get(0, UUID::class.java)
    val hash = row.get(2, String::class.java)
    return if (verifyPassword(
            input.password,
            hash,
        )
    ) {
        AuthResult(userId)
    } else {
        null
    }
}

fun DSLContext.updatePassword(
    userId: UUID,
    password: String,
) {
    require(password.length >= MIN_PASSWORD_LENGTH) {
        "Password is too short (minimum 8 characters)"
    }
    execute(
        "update user_credentials set password_hash = ? where user_id = ?",
        hashPassword(password),
        userId,
    )
}

fun DSLContext.isGoogleUser(userId: UUID): Boolean =
    fetchOptional(
        "select 1 from oauth_identities where user_id = ?",
        userId,
    ).isPresent

fun DSLContext.userForGoogle(user: GoogleUser): UserProfile {
    val userId = findGoogleUser(user) ?: createGoogleUser(user)
    updateGoogleLogin(user)
    return findUsers(listOf(userId)).single()
}

private fun DSLContext.findGoogleUser(user: GoogleUser): UUID? =
    fetchOptional(
        """
            select user_id from oauth_identities
            where issuer = ? and subject = ?
        """.trimIndent(),
        GOOGLE_ISSUER,
        user.sub,
    ).orElse(null)?.get(0, UUID::class.java)

private fun DSLContext.createGoogleUser(user: GoogleUser): UUID {
    val id = UUID.randomUUID()
    transaction { tx ->
        tx.dsl().execute(
            """
                insert into users (
                    id,
                    current_version,
                    current_email
                ) values (?, 1, ?)
            """.trimIndent(),
            id,
            user.email,
        )
        tx.dsl().execute(
            """
                insert into user_versions (
                    user_id,
                    version,
                    email,
                    display_name,
                    avatar_url
                ) values (?, 1, ?, ?, ?)
            """.trimIndent(),
            id,
            user.email,
            user.name?.takeIf(String::isNotBlank)
                ?: user.email.substringBefore('@'),
            // Google picture URLs are remote URLs, while avatar_url deliberately
            // stores only paths served by our own image store.
            null,
        )
        tx.dsl().execute(
            """
                insert into oauth_identities (
                    issuer,
                    subject,
                    user_id,
                    email_at_login
                ) values (?, ?, ?, ?)
            """.trimIndent(),
            GOOGLE_ISSUER,
            user.sub,
            id,
            user.email,
        )
    }
    return id
}

private fun DSLContext.updateGoogleLogin(user: GoogleUser) {
    execute(
        """
            update oauth_identities
                set last_login_at = now(),
                email_at_login = ?
            where issuer = ? and subject = ?
        """.trimIndent(),
        user.email,
        GOOGLE_ISSUER,
        user.sub,
    )
}
