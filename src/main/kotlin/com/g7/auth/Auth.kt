package com.g7.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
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
import io.ktor.server.request.header
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import kotlinx.serialization.Serializable
import org.jooq.DSLContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val GOOGLE_ISSUER = "https://accounts.google.com"
private const val GOOGLE_USERINFO =
    "https://openidconnect.googleapis.com/v1/userinfo"

@Serializable
data class Session(
    val userId: String,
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
    val token: String,
    val userId: UUID,
)

// We should properly use the fields like `given_name`, but whatever for now
@JsonIgnoreProperties(ignoreUnknown = true)
data class GoogleUser(
    val sub: String,
    val email: String,
    val name: String,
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

val ApplicationCall.appPrincipal: AppPrincipal?
    get() =
        jwtPrincipal() ?: runCatching {
            sessions.get<Session>()?.let { session ->
                AppPrincipal(UUID.fromString(session.userId))
            }
        }.getOrNull()

private fun ApplicationCall.jwtPrincipal(): AppPrincipal? {
    val token =
        request.header("Authorization")?.removePrefix("Bearer ") ?: return null
    if (token == request.header("Authorization")) return null
    return runCatching {
        AppPrincipal(UUID.fromString(jwtVerifier().verify(token).subject))
    }.getOrNull()
}

private const val JWT_ISSUER = "local-marketplace"
private const val JWT_TTL_SECONDS = 15 * 60L
private const val PBKDF2_ITERATIONS = 600_000
private const val SALT_BYTES = 16
private const val HASH_BYTES = 32
private val secureRandom = SecureRandom()

private fun jwtAlgorithm(): Algorithm =
    Algorithm.HMAC256(
        (System.getenv("JWT_SECRET") ?: requireEnv("SESSION_SECRET"))
            .toByteArray(),
    )

private fun jwtVerifier() =
    JWT.require(jwtAlgorithm()).withIssuer(JWT_ISSUER).build()

fun issueJwt(
    userId: UUID,
    username: String,
): String =
    JWT
        .create()
        .withIssuer(JWT_ISSUER)
        .withSubject(userId.toString())
        .withClaim("username", username)
        .withIssuedAt(java.util.Date())
        .withExpiresAt(
            java.util.Date(
                System.currentTimeMillis() + JWT_TTL_SECONDS * 1000,
            ),
        ).sign(jwtAlgorithm())

private fun hashPassword(password: String): String {
    val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
    val spec =
        PBEKeySpec(
            password.toCharArray(),
            salt,
            PBKDF2_ITERATIONS,
            HASH_BYTES * 8,
        )
    val hash =
        SecretKeyFactory
            .getInstance(
                "PBKDF2WithHmacSHA256",
            ).generateSecret(spec)
            .encoded
    val encoder = Base64.getUrlEncoder().withoutPadding()
    return $$"""pbkdf2-sha256\$$$PBKDF2_ITERATIONS\$$${
        encoder.encodeToString(
            salt,
        )
    }$${encoder.encodeToString(hash)}"""
}

private fun verifyPassword(
    password: String,
    stored: String,
): Boolean =
    runCatching {
        val parts = stored.split('$')
        require(parts.size == 4 && parts[0] == "pbkdf2-sha256")
        val iterations = parts[1].toInt()
        val salt = Base64.getUrlDecoder().decode(parts[2])
        val expected = Base64.getUrlDecoder().decode(parts[3])
        val actual =
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(
                    PBEKeySpec(
                        password.toCharArray(),
                        salt,
                        iterations,
                        expected.size * 8,
                    ),
                ).encoded
        MessageDigest.isEqual(actual, expected)
    }.getOrDefault(false)

private fun requireEnv(name: String): String =
    System.getenv(name)?.takeIf(String::isNotBlank)
        ?: error("Missing required environment variable: $name")

fun DSLContext.registerUser(input: Registration): AuthResult {
    require(
        input.email.isNotBlank() &&
            input.username.matches(
                Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}"),
            ),
    )
    require(input.password.length >= 8)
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
    return AuthResult(issueJwt(id, input.username.trim()), id)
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
    val username = row.get(1, String::class.java)
    val hash = row.get(2, String::class.java)
    return if (verifyPassword(
            input.password,
            hash,
        )
    ) {
        AuthResult(issueJwt(userId, username), userId)
    } else {
        null
    }
}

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
                    display_name
                ) values (?, 1, ?, ?)
            """.trimIndent(),
            id,
            user.email,
            user.name,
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
