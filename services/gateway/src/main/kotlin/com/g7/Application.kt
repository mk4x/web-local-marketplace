@file:Suppress("TooManyFunctions")

package com.g7

import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.g7.accounts.v1.AccountsServiceGrpcKt.AccountsServiceCoroutineStub
import com.g7.accounts.v1.AuthenticatePasswordRequest
import com.g7.accounts.v1.AuthenticatedAccount
import com.g7.accounts.v1.RegisterRequest
import com.g7.accounts.v1.RevokeSessionRequest
import com.g7.accounts.v1.UpsertGoogleIdentityRequest
import com.g7.accounts.v1.UserProfile
import com.g7.auth.Login
import com.g7.auth.Registration
import com.g7.auth.Session
import com.g7.auth.account
import com.g7.auth.googleUser
import com.g7.auth.googleUserClient
import com.g7.graphql.graphQl
import com.g7.grpc.InternalGrpcClients
import io.grpc.Status
import io.grpc.StatusException
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.OAuthAccessTokenResponse
import io.ktor.server.auth.OAuthServerSettings
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.oauth
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.SessionTransportTransformerMessageAuthentication
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val DEFAULT_PORT = 8080
private val json =
    JsonMapper
        .builder()
        .addModule(
            KotlinModule.Builder().build(),
        ).build()

private data class AuthResponse(
    val user: Map<String, Any?>,
)

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val clients = InternalGrpcClients()
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        monitor.subscribe(ApplicationStopped) { clients.close() }
        install(ContentNegotiation) { jackson() }
        configureSessions()
        configureAuthentication(port)
        configureRouting(clients)
    }.start(wait = true)
}

private fun Application.configureSessions() {
    install(Sessions) {
        cookie<Session>("APP_SESSION") {
            cookie.httpOnly = true
            cookie.path = "/"
            cookie.secure = System.getenv("APP_ENV") == "production"
            cookie.extensions["SameSite"] = "Lax"
            transform(
                SessionTransportTransformerMessageAuthentication(
                    requireEnv("SESSION_SECRET").toByteArray(),
                ),
            )
        }
    }
}

private fun Application.configureAuthentication(port: Int) {
    val oauthClient = HttpClient(CIO)
    monitor.subscribe(ApplicationStopped) { oauthClient.close() }
    install(Authentication) {
        oauth("google") {
            client = oauthClient
            urlProvider =
                {
                    "${System.getenv(
                        "APP_ORIGIN",
                    ) ?: "http://localhost:$port"}/auth/callback"
                }
            settings =
                OAuthServerSettings.OAuth2ServerSettings(
                    name = "google",
                    authorizeUrl =
                        "https://accounts.google.com/o/oauth2/v2/auth",
                    accessTokenUrl = "https://oauth2.googleapis.com/token",
                    requestMethod = HttpMethod.Post,
                    clientId = requireEnv("GOOGLE_CLIENT_ID"),
                    clientSecret = requireEnv("GOOGLE_CLIENT_SECRET"),
                    defaultScopes = listOf("openid", "email", "profile"),
                )
        }
    }
}

private fun Application.configureRouting(clients: InternalGrpcClients) {
    val accounts = clients.accounts
    val userInfo = googleUserClient()
    monitor.subscribe(ApplicationStopped) { userInfo.close() }
    routing {
        authRoutes(accounts)
        get("/api/me") {
            val user = call.account(accounts)?.user
            if (user ==
                null
            ) {
                call.respondText("", status = HttpStatusCode.Unauthorized)
            } else {
                call.respondProfile(user)
            }
        }
        get("/api/hello") {
            call.respondText(
                """{"message":"Hello from Ktor"}""",
                ContentType.Application.Json,
            )
        }
        authenticate("google") {
            get("/auth/login") {}
            get("/auth/callback") {
                val token = call.principal<OAuthAccessTokenResponse.OAuth2>()
                if (token == null) {
                    call.respondText("", status = HttpStatusCode.Unauthorized)
                } else {
                    val user = userInfo.googleUser(token)
                    val account =
                        accounts.upsertGoogleIdentity(
                            UpsertGoogleIdentityRequest
                                .newBuilder()
                                .setSubject(user.sub)
                                .setEmail(user.email)
                                .setDisplayName(user.name.orEmpty())
                                .build(),
                        )
                    call.sessions.set(Session(account.sessionToken))
                    call.respondRedirect("/")
                }
            }
        }
    }
    graphQl(
        accounts,
        clients.catalog,
        clients.recommendations,
        clients.messaging,
    )
}

private fun Route.authRoutes(accounts: AccountsServiceCoroutineStub) {
    post("/api/auth/logout") {
        call.sessions.get<Session>()?.let {
            accounts.revokeSession(
                RevokeSessionRequest
                    .newBuilder()
                    .setSessionToken(
                        it.token,
                    ).build(),
            )
        }
        call.sessions.clear<Session>()
        call.respondText("", status = HttpStatusCode.NoContent)
    }
    registrationRoute(accounts)
    post("/api/auth/login") {
        val input = call.receiveJson<Login>() ?: return@post
        val result =
            try {
                accounts.authenticatePassword(
                    AuthenticatePasswordRequest
                        .newBuilder()
                        .setUsername(
                            input.username,
                        ).setPassword(input.password)
                        .build(),
                )
            } catch (error: StatusException) {
                if (error.status.code !=
                    Status.Code.UNAUTHENTICATED
                ) {
                    throw error
                }
                call.authError(
                    "Invalid username or password",
                    HttpStatusCode.Unauthorized,
                )
                return@post
            }
        call.respondAccount(result)
    }
}

private fun Route.registrationRoute(accounts: AccountsServiceCoroutineStub) {
    post("/api/auth/register") {
        val input = call.receiveJson<Registration>() ?: return@post
        val result =
            try {
                accounts.register(
                    RegisterRequest
                        .newBuilder()
                        .setEmail(input.email)
                        .setUsername(
                            input.username,
                        ).setPassword(input.password)
                        .build(),
                )
            } catch (error: StatusException) {
                val status =
                    when (error.status.code) {
                        Status.Code.ALREADY_EXISTS -> HttpStatusCode.Conflict
                        Status.Code.INVALID_ARGUMENT ->
                            HttpStatusCode.BadRequest
                        else -> throw error
                    }
                call.authError(
                    error.status.description ?: "Registration failed",
                    status,
                )
                return@post
            }
        call.respondAccount(result)
    }
}

private suspend fun ApplicationCall.respondAccount(
    account: AuthenticatedAccount,
) {
    sessions.set(Session(account.sessionToken))
    respondProfile(account.user)
}

private suspend fun ApplicationCall.authError(
    message: String,
    status: HttpStatusCode,
) {
    respondText(
        json.writeValueAsString(mapOf("error" to message)),
        ContentType.Application.Json,
        status,
    )
}

private suspend inline fun <reified T> ApplicationCall.receiveJson(): T? =
    runCatching { json.readValue(receiveText(), T::class.java) }
        .onFailure {
            if (it is CancellationException) {
                currentCoroutineContext()
                    .ensureActive()
            }
        }.getOrElse {
            respondText(
                "{\"error\":\"Invalid request\"}",
                status = HttpStatusCode.BadRequest,
            )
            null
        }

private suspend fun ApplicationCall.respondProfile(profile: UserProfile) {
    respondText(
        json.writeValueAsString(
            AuthResponse(
                mapOf(
                    "id" to profile.id,
                    "version" to profile.version,
                    "email" to profile.email,
                    "displayName" to profile.displayName,
                    "phone" to profile.phone.takeIf { profile.hasPhone() },
                    "bio" to profile.bio.takeIf { profile.hasBio() },
                    "avatarUrl" to
                        profile.avatarUrl.takeIf { profile.hasAvatarUrl() },
                    "locale" to profile.locale,
                    "lon" to
                        profile.longitude.takeIf {
                            profile.hasLongitude()
                        },
                    "lat" to
                        profile.latitude.takeIf {
                            profile.hasLatitude()
                        },
                    "isGoogleUser" to profile.isGoogleUser,
                ),
            ),
        ),
        ContentType.Application.Json,
    )
}

private fun requireEnv(name: String): String =
    System.getenv(name)?.takeIf(String::isNotBlank)
        ?: error("Missing required environment variable: $name")
