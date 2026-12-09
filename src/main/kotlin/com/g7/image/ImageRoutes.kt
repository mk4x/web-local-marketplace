package com.g7.image

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.MultiPartData
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray

private const val MAX_IMAGE_BYTES = 12L * 1024 * 1024 // 12 MB
private const val MAX_FILES_PER_REQUEST = 5

private data class UploadResponse(val paths: List<String>)

private data class ErrorResponse(val error: String)

private sealed interface ImageValidationError {
    data object NoFiles : ImageValidationError

    data class TooManyFiles(val max: Int) : ImageValidationError

    data class TooLarge(val maxBytes: Long) : ImageValidationError

    data class UnsupportedType(val declared: ContentType?) : ImageValidationError
}

private fun ImageValidationError.toHttp(): Pair<HttpStatusCode, String> =
    when (this) {
        ImageValidationError.NoFiles ->
            HttpStatusCode.BadRequest to "No files uploaded"

        is ImageValidationError.TooManyFiles ->
            HttpStatusCode.PayloadTooLarge to "Too many files (max $max)"

        is ImageValidationError.TooLarge ->
            HttpStatusCode.PayloadTooLarge to "File exceeds $maxBytes bytes"

        is ImageValidationError.UnsupportedType ->
            HttpStatusCode.UnsupportedMediaType to
                    "Unsupported type: ${declared ?: "none"}"
    }

fun Routing.images(store: ImageStore) {
    post("/images/{folder}") {
        val folder = ImageFolder.parse(call.parameters["folder"].orEmpty())
        if (folder == null) {
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("Invalid folder"),
            )
            return@post
        }

        val result =
            withContext(Dispatchers.IO) {
                call.receiveImages(store, folder)
            }

        when (result) {
            is UploadResult.Ok ->
                call.respond(UploadResponse(result.paths))

            is UploadResult.Bad ->
                call.respond(
                    result.status,
                    ErrorResponse(result.message),
                )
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

private sealed interface CollectResult {
    data class Ok(val paths: List<String>) : CollectResult

    data class Invalid(
        val error: ImageValidationError,
        val saved: List<String>,
    ) : CollectResult
}

private sealed interface ReadPartResult {
    data class Ok(val part: ImagePart) : ReadPartResult

    data class Invalid(val error: ImageValidationError) : ReadPartResult
}

private data class ImagePart(val bytes: ByteArray, val contentType: ContentType)

private suspend fun ApplicationCall.receiveImages(
    store: ImageStore,
    folder: ImageFolder,
): UploadResult {
    val collected = receiveMultipart().collectImages(store, folder)

    return when (collected) {
        is CollectResult.Ok -> UploadResult.Ok(collected.paths)

        is CollectResult.Invalid -> {
            // Roll back if entire batch doesn't succeed
            withContext(Dispatchers.IO) {
                for (key in collected.saved) {
                    val _ = runCatching { store.delete(key) }
                }
            }
            val [status, message] = collected.error.toHttp()
            UploadResult.Bad(status, message)
        }
    }
}

private suspend fun MultiPartData.collectImages(
    store: ImageStore,
    folder: ImageFolder,
): CollectResult {
    val paths = ArrayList<String>()
    var filesSeen = 0

    while (true) {
        val part = readPart() ?: break
        try {
            if (part is PartData.FileItem) {
                filesSeen++
                if (filesSeen > MAX_FILES_PER_REQUEST) {
                    return CollectResult.Invalid(
                        ImageValidationError.TooManyFiles(MAX_FILES_PER_REQUEST),
                        paths,
                    )
                }

                when (val read = part.readImage()) {
                    is ReadPartResult.Ok -> {
                        paths += withContext(Dispatchers.IO) {
                            store.save(
                                folder,
                                read.part.contentType,
                                read.part.bytes.inputStream(),
                                read.part.bytes.size.toLong(),
                            )
                        }
                    }

                    is ReadPartResult.Invalid -> return CollectResult.Invalid(
                        read.error,
                        paths,
                    )
                }
            }
        } finally {
            part.release()
        }
    }

    return if (paths.isEmpty()) {
        CollectResult.Invalid(ImageValidationError.NoFiles, emptyList())
    } else {
        CollectResult.Ok(paths)
    }
}

private fun PartData.FileItem.declaredSize(): Long =
    headers["Content-Length"]?.toLongOrNull() ?: -1L

private suspend fun PartData.FileItem.readImage(): ReadPartResult {
    if (declaredSize() > MAX_IMAGE_BYTES) {
        return ReadPartResult.Invalid(
            ImageValidationError.TooLarge(MAX_IMAGE_BYTES),
        )
    }
    val packet = provider().readBuffer(MAX_IMAGE_BYTES + 1)
    val bytes = packet.readByteArray()
    if (bytes.size > MAX_IMAGE_BYTES) {
        return ReadPartResult.Invalid(
            ImageValidationError.TooLarge(MAX_IMAGE_BYTES),
        )
    }
    val contentType = validateImageContentType(
        contentType?.withoutParameters(),
        bytes,
    )
    return when (contentType) {
        is ContentTypeValidation.Ok -> ReadPartResult.Ok(
            ImagePart(bytes, contentType.contentType),
        )

        is ContentTypeValidation.Invalid -> ReadPartResult.Invalid(
            ImageValidationError.UnsupportedType(contentType.declared),
        )
    }
}

private sealed interface ContentTypeValidation {
    data class Ok(val contentType: ContentType) : ContentTypeValidation

    data class Invalid(val declared: ContentType?) : ContentTypeValidation
}

private fun validateImageContentType(
    contentType: ContentType?,
    bytes: ByteArray,
): ContentTypeValidation {
    val ok =
        contentType == ContentType.Image.JPEG ||
                contentType == ContentType.Image.PNG
    return if (ok) {
        ContentTypeValidation.Ok(contentType)
    } else {
        ContentTypeValidation.Invalid(contentType)
    }
}