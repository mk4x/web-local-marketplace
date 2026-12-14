package com.g7.image

import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.nio.file.Path

private const val DEFAULT_PORT = 8081

fun main() {
    var port = DEFAULT_PORT
    val portFromEnv = System.getenv("PORT")
    if (portFromEnv != null) {
        port = portFromEnv.toInt()
    }

    var folder = "images"
    val folderFromEnv = System.getenv("IMAGES_DIR")
    if (folderFromEnv != null) {
        folder = folderFromEnv
    }
    val store =
        FileSystemImageStore(Path.of(folder).toAbsolutePath().normalize())

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        install(ContentNegotiation) { jackson() }
        routing {
            get("/health") { call.respondText("ok") }
            images(store)
        }
    }.start(wait = true)
}
