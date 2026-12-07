package com.g7.image

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.ktor.server.response.respondText

private const val MAX_IMAGE_BYTES = 12L * 1024 * 1024 // 12 MB
private const val MAX_FILES_PER_REQUEST = 5

private val json = jacksonObjectMapper()

fun Routing.images(store: ImageStore) {
    post("/images/{folder}") {
        val folder = call.parameters["folder"].orEmpty()
        when (val result = withContext(Dispatchers.IO) { call.receiveImages(store, folder) }) {
            is UploadResult.Ok -> call.respondText(
                json.writeValueAsString(mapOf("paths" to result.paths)),
                ContentType.Application.Json,
            )
            is UploadResult.Bad -> call.respondText(
                json.writeValueAsString(mapOf("error" to result.message)),
                ContentType.Application.Json,
                result.status,
            )
        }
    }

    get("/images/{folder}/{name}") {
        val folder = call.parameters["folder"].orEmpty()
        val name = call.parameters["name"].orEmpty()
        val path = store.resolve("$folder/$name")

        if (path == null) {
            call.respond(HttpStatusCode.NotFound)
        } else {
            withContext(Dispatchers.IO) { call.respondFile(path.toFile()) }
        }
    }
}

private sealed interface UploadResult {
    data class Ok(val paths: List<String>) : UploadResult
    data class Bad(val status: HttpStatusCode, val message: String) : UploadResult
}

private class TooManyFiles : RuntimeException()
private class TooLarge: RuntimeException()
private class UnsupportedType(val type: String?) : RuntimeException()

private suspend fun ApplicationCall.receiveImages(
    store: ImageStore,
    folder: String,
): UploadResult {
    // Check folder name is proper
    if (!folder.matches(Regex("[a-z0-9_]{1,32}"))) {
        return UploadResult.Bad(HttpStatusCode.BadRequest, "Invalid folder")
    }

    val parts = receiveMultipart()
    val paths = ArrayList<String>()

    try {
        while (true) {
            // Break if null, since null means no more parts
            val part = parts.readPart() ?: break

            if (part is PartData.FileItem) {
                if (paths.size >= MAX_FILES_PER_REQUEST) {
                    throw TooManyFiles()
                }
                val contentType = part.contentType?.withoutParameters()
                if (contentType != ContentType.Image.JPEG && contentType != ContentType.Image.PNG) {
                    throw UnsupportedType(contentType?.toString())
                }
                val size = part.headers["Content-Length"]?.toLongOrNull() ?: -1
                if (size > MAX_IMAGE_BYTES) {
                    throw TooLarge()
                }

                val channel = part.provider()
                val packet = channel.readBuffer(MAX_IMAGE_BYTES + 1)
                val bytes = packet.readByteArray()

                if (bytes.size > MAX_IMAGE_BYTES) {
                    throw TooLarge()
                }

                val path = withContext(Dispatchers.IO) {
                    store.save(folder, part.originalFileName, bytes.inputStream(), bytes.size.toLong())
                }
                paths += path
            }

            part.release()
        }
    } catch (_: TooManyFiles) {
        return UploadResult.Bad(HttpStatusCode.PayloadTooLarge, "Too many files (max $MAX_FILES_PER_REQUEST)")
    } catch (_: TooLarge) {
        return UploadResult.Bad(HttpStatusCode.PayloadTooLarge, "File exceeds $MAX_IMAGE_BYTES bytes")
    } catch (e: UnsupportedType) {
        return UploadResult.Bad(HttpStatusCode.UnsupportedMediaType, "Unsupported type: ${e.type ?: "none"}")
    } catch (e: IllegalArgumentException) {
        return UploadResult.Bad(HttpStatusCode.BadRequest, e.message ?: "Bad request")
    }

    return UploadResult.Ok(paths)
}
