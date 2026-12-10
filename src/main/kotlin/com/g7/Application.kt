package com.g7

import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.g7.auth.Login
import com.g7.auth.Registration
import com.g7.auth.Session
import com.g7.auth.appPrincipal
import com.g7.auth.googleUser
import com.g7.auth.loginUser
import com.g7.auth.registerUser
import com.g7.auth.userForGoogle
import com.g7.db.Database
import com.g7.graphql.graphQl
import com.g7.user.findUsers
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.OAuthAccessTokenResponse
import io.ktor.server.auth.OAuthServerSettings
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.oauth
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.sessions.SessionTransportTransformerMessageAuthentication
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.flywaydb.core.Flyway
import org.jooq.DSLContext
import org.postgresql.util.PSQLException

private const val DEFAULT_PORT = 8080
private val json =
    JsonMapper
        .builder()
        .addModule(KotlinModule.Builder().build())
        .build()

private data class AuthResponse(
    val user: Map<String, Any?>,
)

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val database = Database()

    Flyway
        .configure()
        .dataSource(database.dataSource)
        .load()
        .migrate()

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        configureSessions()
        configureAuthentication(port)
        configureRouting(database.dsl)
    }.start(wait = true)
}

private fun Application.configureSessions() {
    install(Sessions) {
        cookie<Session>("APP_SESSION") {
            cookie.httpOnly = true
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
    install(Authentication) {
        oauth("google") {
            client = HttpClient(CIO)
            urlProvider = {
                "${
                    System.getenv(
                        "APP_ORIGIN",
                    ) ?: "http://localhost:$port"
                }/auth/callback"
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

private fun Application.configureRouting(db: DSLContext) {
    routing {
        post("/api/auth/logout") {
            call.sessions.clear<Session>()
            call.respondText("", status = HttpStatusCode.NoContent)
        }

        post("/api/auth/register") {
            val input =
                runCatching {
                    json.readValue(call.receiveText(), Registration::class.java)
                }.onFailure {
                    if (it is CancellationException) {
                        currentCoroutineContext()
                            .ensureActive()
                    }
                }.getOrNull()
            if (input == null) {
                call.respondText(
                    "{\"error\":\"Invalid request\"}",
                    status = HttpStatusCode.BadRequest,
                )
                return@post
            }
            val result =
                runCatching {
                    db.registerUser(input)
                }.getOrElse { error ->
                    val message = registrationError(error)
                    val status =
                        if (message != "Registration failed") {
                            HttpStatusCode.Conflict
                        } else {
                            HttpStatusCode.BadRequest
                        }
                    call.respondText(
                        "{\"error\":\"$message\"}",
                        status = status,
                    )
                    return@post
                }
            val profile = db.findUsers(listOf(result.userId)).single()
            call.sessions.set(Session(result.userId.toString()))
            call.respondText(
                json.writeValueAsString(
                    AuthResponse(
                        mapOf(
                            "id" to profile.id,
                            "email" to profile.email.address,
                            "displayName" to profile.displayName,
                        ),
                    ),
                ),
                ContentType.Application.Json,
            )
        }

        post("/api/auth/login") {
            val input =
                runCatching {
                    json.readValue(call.receiveText(), Login::class.java)
                }.onFailure {
                    if (it is CancellationException) {
                        currentCoroutineContext()
                            .ensureActive()
                    }
                }.getOrNull()
            val result = input?.let { db.loginUser(it) }
            if (result == null) {
                call.respondText(
                    "{\"error\":\"Invalid username or password\"}",
                    status = HttpStatusCode.Unauthorized,
                )
                return@post
            }
            val profile = db.findUsers(listOf(result.userId)).single()
            call.sessions.set(Session(result.userId.toString()))
            call.respondText(
                json.writeValueAsString(
                    AuthResponse(
                        mapOf(
                            "id" to profile.id,
                            "email" to profile.email.address,
                            "displayName" to profile.displayName,
                        ),
                    ),
                ),
                ContentType.Application.Json,
            )
        }

        get("/api/me") {
            val principal = call.appPrincipal
            if (principal == null) {
                call.respondText("", status = HttpStatusCode.Unauthorized)
                return@get
            }

            val profile = db.findUsers(listOf(principal.userId)).singleOrNull()
            if (profile == null) {
                call.respondText("", status = HttpStatusCode.Unauthorized)
                return@get
            }

            call.respondText(
                json.writeValueAsString(
                    mapOf(
                        "id" to profile.id,
                        "email" to profile.email.address,
                        "displayName" to profile.displayName,
                    ),
                ),
                ContentType.Application.Json,
            )
        }

        authenticate("google") {
            get("/auth/login") {}
            get("/auth/callback") {
                val token =
                    call.principal<OAuthAccessTokenResponse.OAuth2>()
                if (token == null) {
                    call.respondText(
                        text = "",
                        contentType = ContentType.Text.Plain,
                        status = HttpStatusCode.Unauthorized,
                    )
                    return@get
                }

                val profile = db.userForGoogle(googleUser(token))
                call.sessions.set(Session(profile.id.toString()))
                call.respondRedirect("/")
            }
        }

        get("/api/hello") {
            call.respondText(
                """{"message":"Hello from Ktor"}""",
                ContentType.Application.Json,
            )
        }
    }

    graphQl(db)
}

private fun requireEnv(name: String): String =
    System.getenv(name)?.takeIf(String::isNotBlank)
        ?: error("Missing required environment variable: $name")

private fun registrationError(error: Throwable): String {
    var cause: Throwable? = error
    while (cause != null) {
        if (cause is PSQLException && cause.sqlState == "23505") {
            return when (cause.serverErrorMessage?.constraint) {
                "users_current_email_key" -> "Email is already in use"
                "user_credentials_username_key" -> "Username is already in use"
                else -> "Email or username is already in use"
            }
        }
        cause = cause.cause
    }
    return "Registration failed"
}
