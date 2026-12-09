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
import java.util.UUID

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
        runCatching {
            sessions.get<Session>()?.let { session ->
                AppPrincipal(UUID.fromString(session.userId))
            }
        }.getOrNull()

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
            set last_login_at = now(), email_at_login = ?
            where issuer = ? and subject = ?
        """.trimIndent(),
        user.email,
        GOOGLE_ISSUER,
        user.sub,
    )
}
