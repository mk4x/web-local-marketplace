package com.g7.auth

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.g7.accounts.v1.AccountsServiceGrpcKt.AccountsServiceCoroutineStub
import com.g7.accounts.v1.AuthenticatedAccount
import com.g7.accounts.v1.ResolveSessionRequest
import io.grpc.Status
import io.grpc.StatusException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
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
import java.util.UUID

@Serializable
data class Session(
    val token: String,
)

data class AppPrincipal(
    val userId: UUID,
    val token: String,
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

@JsonIgnoreProperties(ignoreUnknown = true)
data class GoogleUser(
    val sub: String,
    val email: String,
    val name: String?,
)

fun googleUserClient() =
    HttpClient {
        install(ContentNegotiation) { jackson() }
    }

suspend fun HttpClient.googleUser(
    token: OAuthAccessTokenResponse.OAuth2,
): GoogleUser =
    get("https://openidconnect.googleapis.com/v1/userinfo") {
        header(HttpHeaders.Authorization, "Bearer ${token.accessToken}")
    }.body()

suspend fun ApplicationCall.account(
    accounts: AccountsServiceCoroutineStub,
): AuthenticatedAccount? {
    val session = sessions.get<Session>() ?: return null
    return try {
        accounts.resolveSession(
            ResolveSessionRequest
                .newBuilder()
                .setSessionToken(
                    session.token,
                ).build(),
        )
    } catch (error: StatusException) {
        if (error.status.code in
            setOf(Status.Code.UNAUTHENTICATED, Status.Code.NOT_FOUND)
        ) {
            null
        } else {
            throw error
        }
    }
}

suspend fun ApplicationCall.appPrincipal(
    accounts: AccountsServiceCoroutineStub,
): AppPrincipal? =
    account(accounts)?.let {
        AppPrincipal(UUID.fromString(it.user.id), it.sessionToken)
    }
