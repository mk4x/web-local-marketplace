package com.g7.image

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.MultiPartData
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray

private const val MAX_IMAGE_BYTES = 12L * 1024 * 1024 // 12 MB
private const val MAX_FILES_PER_REQUEST = 5

private val FOLDER = Regex("[a-z0-9_]{1,32}")

private val json = jacksonObjectMapper()

fun Routing.images(store: ImageStore) {
    post("/images/{folder}") {
        val folder = call.parameters["folder"].orEmpty()
        val result =
            withContext(Dispatchers.IO) {
                call.receiveImages(store, folder)
            }

        when (result) {
            is UploadResult.Ok -> {
                val body =
                    json.writeValueAsString(
                        mapOf(
                            "paths" to result.paths,
                        ),
                    )
                call.respondText(
                    body,
                    ContentType.Application.Json,
                )
            }

            is UploadResult.Bad -> {
                val body =
                    json.writeValueAsString(
                        mapOf(
                            "error" to result.message,
                        ),
                    )
                call.respondText(
                    body,
                    ContentType.Application.Json,
                    result.status,
                )
            }
        }
    }

    get("/images/{folder}/{name}") {
        val folder = call.parameters["folder"].orEmpty()
        val name = call.parameters["name"].orEmpty()
        val key = "$folder/$name"
        val bytes = withContext(Dispatchers.IO) {
            store.open(key)?.use { it.readBytes() }
        }

        if (bytes == null) {
            call.respond(HttpStatusCode.NotFound)
        } else {
            call.respondBytes(bytes, contentTypeFor(key))
        }
    }
}

private fun contentTypeFor(key: String): ContentType =
    when (key.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "png" -> ContentType.Image.PNG
        else -> ContentType.Application.OctetStream
    }

private sealed interface UploadResult {
    data class Ok(
        val paths: List<String>,
    ) : UploadResult

    data class Bad(
        val status: HttpStatusCode,
        val message: String,
    ) : UploadResult
}

private class TooManyFiles : RuntimeException()

private class TooLarge : RuntimeException()

private class UnsupportedType(
    val type: String?,
) : RuntimeException()

private suspend fun ApplicationCall.receiveImages(
    store: ImageStore,
    folder: String,
): UploadResult {
    if (!folder.matches(FOLDER)) {
        return bad(
            HttpStatusCode.BadRequest,
            "Invalid folder"
        )
    }

    val paths = ArrayList<String>()
    return try {
        receiveMultipart().collectImages(store, folder, paths)
        UploadResult.Ok(paths)
    } catch (_: TooManyFiles) {
        bad(
            HttpStatusCode.PayloadTooLarge,
            "Too many files (max $MAX_FILES_PER_REQUEST)",
        )
    } catch (_: TooLarge) {
        bad(
            HttpStatusCode.PayloadTooLarge,
            "File exceeds $MAX_IMAGE_BYTES bytes",
        )
    } catch (e: UnsupportedType) {
        bad(
            HttpStatusCode.UnsupportedMediaType,
            "Unsupported type: ${e.type ?: "none"}",
        )
    } catch (e: IllegalArgumentException) {
        bad(
            HttpStatusCode.BadRequest,
            e.message ?: "Bad request")
    }
}

private fun bad(
    status: HttpStatusCode,
    message: String,
) = UploadResult.Bad(status, message)

private suspend fun MultiPartData.collectImages(
    store: ImageStore,
    folder: String,
    paths: MutableList<String>,
) {
    while (true) {
        val part = readPart() ?: break
        try {
            if (part is PartData.FileItem) {
                handlePart(part, store, folder, paths)
            }

        } finally {
            part.release()
        }
    }
}

private suspend fun handlePart(
    part: PartData.FileItem,
    store: ImageStore,
    folder: String,
    paths: MutableList<String>,
) {
    val (bytes, contentType) = part.readImage()
    paths += withContext(Dispatchers.IO) {
        store.save(
            folder,
            contentType,
            bytes.inputStream(),
            bytes.size.toLong()
        )
    }
}

private fun PartData.FileItem.declaredSize(): Long =
    headers["Content-Length"]?.toLongOrNull() ?: -1L

private data class ImagePart(val bytes: ByteArray, val contentType: ContentType)

private suspend fun PartData.FileItem.readImage(): ImagePart {
    if (declaredSize() > MAX_IMAGE_BYTES) throw TooLarge()
    val packet = provider().readBuffer(MAX_IMAGE_BYTES + 1)
    val bytes = packet.readByteArray()
    if (bytes.size > MAX_IMAGE_BYTES) throw TooLarge()
    val contentType = validateImageContentType(
        contentType?.withoutParameters(),
        bytes,
    )
    return ImagePart(bytes, contentType)
}

private fun validateImageContentType(
    contentType: ContentType?,
    bytes: ByteArray
): ContentType {
    val ok =
        contentType == ContentType.Image.JPEG ||
                contentType == ContentType.Image.PNG
    if (!ok) throw UnsupportedType(contentType?.toString())

    return contentType
}
