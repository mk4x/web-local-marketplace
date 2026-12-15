@file:Suppress("TooManyFunctions")

package com.g7

import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.g7.auth.Login
import com.g7.auth.Registration
import com.g7.auth.Session
import com.g7.auth.appPrincipal
import com.g7.auth.createSession
import com.g7.auth.googleUser
import com.g7.auth.isGoogleUser
import com.g7.auth.loginUser
import com.g7.auth.registerUser
import com.g7.auth.revokeSession
import com.g7.auth.userForGoogle
import com.g7.db.Database
import com.g7.demo.seedDemoData
import com.g7.graphql.graphQl
import com.g7.grpc.InternalGrpcClients
import com.g7.image.FileSystemImageStore
import com.g7.user.UserProfile
import com.g7.user.findUsers
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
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
import org.flywaydb.core.Flyway
import org.jooq.DSLContext
import org.postgresql.util.PSQLException
import java.nio.file.Path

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
    val database = Database()
    val imageFolder = System.getenv("IMAGES_DIR") ?: "images"
    val imageStore =
        FileSystemImageStore(Path.of(imageFolder).toAbsolutePath().normalize())
    Flyway
        .configure()
        .dataSource(database.dataSource)
        .load()
        .migrate()
    if (System.getenv("DEMO_DATA").equals("true", ignoreCase = true)) {
        seedDemoData(database.dsl, imageStore)
    }
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        install(ContentNegotiation) { jackson() }
        configureSessions()
        configureAuthentication(port)
        configureRouting(database.dsl)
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
    install(Authentication) {
        oauth("google") {
            client = HttpClient(CIO)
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

private fun Application.configureRouting(db: DSLContext) {
    routing {
        authRoutes(db)
        get("/api/me") {
            val id = call.appPrincipal(db)?.userId
            val profile = id?.let { db.findUsers(listOf(it)).singleOrNull() }
            if (profile ==
                null
            ) {
                call.respondText("", status = HttpStatusCode.Unauthorized)
            } else {
                call.respondProfile(profile, db.isGoogleUser(profile.id))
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
                if (token ==
                    null
                ) {
                    call.respondText(
                        "",
                        status = HttpStatusCode.Unauthorized,
                    )
                } else {
                    val profile = db.userForGoogle(googleUser(token))
                    call.sessions.set(db.createSession(profile.id))
                    call.respondRedirect("/")
                }
            }
        }
    }
    val clients = InternalGrpcClients()
    graphQl(db, clients.catalog, clients.recommendations)
}

private fun Route.authRoutes(db: DSLContext) {
    post("/api/auth/logout") {
        db.revokeSession(call.sessions.get<Session>())
        call.sessions.clear<Session>()
        call.respondText("", status = HttpStatusCode.NoContent)
    }
    post("/api/auth/register") {
        val input = call.receiveJson<Registration>() ?: return@post
        val result =
            runCatching { db.registerUser(input) }.getOrElse {
                call.respondRegistrationError(it)
                return@post
            }
        call.sessions.set(db.createSession(result.userId))
        call.respondProfile(db.findUsers(listOf(result.userId)).single(), false)
    }
    post("/api/auth/login") {
        val input = call.receiveJson<Login>() ?: return@post
        val result = db.loginUser(input)
        if (result ==
            null
        ) {
            call.respondText(
                "{\"error\":\"Invalid username or password\"}",
                status = HttpStatusCode.Unauthorized,
            )
            return@post
        }
        call.sessions.set(db.createSession(result.userId))
        call.respondProfile(db.findUsers(listOf(result.userId)).single(), false)
    }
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

private suspend fun ApplicationCall.respondProfile(
    profile: UserProfile,
    google: Boolean,
) {
    respondText(
        json.writeValueAsString(
            AuthResponse(
                mapOf(
                    "id" to profile.id,
                    "version" to profile.version,
                    "email" to profile.email.address,
                    "displayName" to profile.displayName,
                    "phone" to profile.phone,
                    "bio" to profile.bio,
                    "avatarUrl" to profile.avatarUrl,
                    "locale" to profile.locale,
                    "lon" to profile.lon,
                    "lat" to profile.lat,
                    "isGoogleUser" to google,
                ),
            ),
        ),
        ContentType.Application.Json,
    )
}

private suspend fun ApplicationCall.respondRegistrationError(error: Throwable) {
    val message = registrationError(error)
    respondText(
        "{\"error\":\"$message\"}",
        status =
            if (message ==
                "Registration failed"
            ) {
                HttpStatusCode.BadRequest
            } else {
                HttpStatusCode.Conflict
            },
    )
}

private fun requireEnv(name: String): String =
    System.getenv(name)?.takeIf(String::isNotBlank)
        ?: error("Missing required environment variable: $name")

private fun registrationError(error: Throwable): String {
    var cause: Throwable? = error
    while (cause != null) {
        if (cause is PSQLException &&
            cause.sqlState == "23505"
        ) {
            return when (cause.serverErrorMessage?.constraint) {
                "users_current_email_key" -> "Email is already in use"
                "user_credentials_username_key" -> "Username is already in use"
                else -> "Email or username is already in use"
            }
        }
        cause = cause.cause
    }
    val message = error.message
    // if we cannot distinguish the error message on these 3
    // just say registration failed
    var text = "Registration failed"
    if (message == "Email is invalid" ||
        message == "Username is invalid" ||
        message == "Password is too short (minimum 8 characters)"
    ) {
        text = message
    }
    return text
}
