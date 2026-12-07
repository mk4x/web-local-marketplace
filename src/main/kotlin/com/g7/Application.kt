package com.g7

import com.g7.auth.Session
import com.g7.auth.googleUser
import com.g7.auth.userForGoogle
import com.g7.db.Database
import com.g7.graphql.graphQl
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.ContentType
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
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.sessions.SessionTransportTransformerMessageAuthentication
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set
import org.flywaydb.core.Flyway
import org.jooq.DSLContext

private const val DEFAULT_PORT = 8080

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
                    clientId = requireEnv("GOOGLE_CLIENT_ID"),
                    clientSecret = requireEnv("GOOGLE_CLIENT_SECRET"),
                    defaultScopes = listOf("openid", "email", "profile"),
                )
        }
    }
}

private fun Application.configureRouting(db: DSLContext) {
    routing {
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
