@file:Suppress("TooManyFunctions")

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
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

private const val MAX_IMAGE_BYTES = 12L * 1024 * 1024 // 12 MB
private const val MAX_FILES_PER_REQUEST = 5
private const val MAX_DIMENSION = 4096
private const val READ_BUFFER_BYTES = 8192

private val PNG_SIGNATURE =
    byteArrayOf(
        0x89.toByte(),
        0x50.toByte(),
        0x4E.toByte(),
        0x47.toByte(),
    )

private val JPG_SIGNATURE =
    byteArrayOf(
        0xFF.toByte(),
        0xD8.toByte(),
        0xFF.toByte(),
    )

private data class UploadResponse(
    val paths: List<String>,
)

private data class ErrorResponse(
    val error: String,
)

private sealed interface ImageValidationError {
    data object NoFiles : ImageValidationError

    data class TooManyFiles(
        val max: Int,
    ) : ImageValidationError

    data class TooLarge(
        val maxBytes: Long,
    ) : ImageValidationError

    data class UnsupportedType(
        val declared: ContentType?,
    ) : ImageValidationError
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
        val bytes =
            withContext(Dispatchers.IO) {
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
    when (
        key
            .substringAfterLast(
                '.',
                "",
            ).lowercase()
    ) {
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
    data class Ok(
        val paths: List<String>,
    ) : CollectResult

    data class Invalid(
        val error: ImageValidationError,
        val saved: List<String>,
    ) : CollectResult
}

private sealed interface ReadPartResult {
    data class Ok(
        val part: ImagePart,
    ) : ReadPartResult

    data class Invalid(
        val error: ImageValidationError,
    ) : ReadPartResult
}

private data class ImagePart(
    val bytes: ByteArray,
    val contentType: ContentType,
)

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
                    store.delete(key)
                }
            }
            val http = collected.error.toHttp()
            UploadResult.Bad(http.first, http.second)
        }
    }
}

private suspend fun MultiPartData.collectImages(
    store: ImageStore,
    folder: ImageFolder,
): CollectResult {
    val paths = ArrayList<String>()
    var filesSeen = 0
    var failure: CollectResult.Invalid? = null

    while (failure == null) {
        val part = readPart() ?: break
        try {
            val outcome = part.handlePart(store, folder, filesSeen, paths)
            filesSeen = outcome.filesSeen
            failure = outcome.invalid
        } finally {
            part.release()
        }
    }

    return failure ?: if (paths.isEmpty()) {
        CollectResult.Invalid(
            ImageValidationError.NoFiles,
            emptyList(),
        )
    } else {
        CollectResult.Ok(paths)
    }
}

private data class PartHandleResult(
    val filesSeen: Int,
    val invalid: CollectResult.Invalid? = null,
)

private suspend fun PartData.handlePart(
    store: ImageStore,
    folder: ImageFolder,
    filesSeen: Int,
    paths: MutableList<String>,
): PartHandleResult =
    if (this !is PartData.FileItem) {
        PartHandleResult(filesSeen)
    } else {
        val nextSeen = filesSeen + 1
        when {
            nextSeen > MAX_FILES_PER_REQUEST ->
                PartHandleResult(
                    nextSeen,
                    CollectResult.Invalid(
                        ImageValidationError.TooManyFiles(
                            MAX_FILES_PER_REQUEST,
                        ),
                        paths.toList(),
                    ),
                )

            else ->
                when (val read = readImage()) {
                    is ReadPartResult.Ok -> {
                        paths +=
                            store.save(
                                folder,
                                read.part.contentType,
                                read.part.bytes.inputStream(),
                                read.part.bytes.size
                                    .toLong(),
                            )
                        PartHandleResult(nextSeen)
                    }

                    is ReadPartResult.Invalid ->
                        PartHandleResult(
                            nextSeen,
                            CollectResult.Invalid(
                                read.error,
                                paths.toList(),
                            ),
                        )
                }
        }
    }

private fun PartData.FileItem.declaredSize(): Long =
    headers["Content-Length"]?.toLongOrNull() ?: -1L

private suspend fun PartData.FileItem.readImage(): ReadPartResult {
    val tooLarge =
        ReadPartResult.Invalid(
            ImageValidationError.TooLarge(MAX_IMAGE_BYTES),
        )

    val bytes =
        if (declaredSize() > MAX_IMAGE_BYTES) {
            null
        } else {
            readAllBytesBounded(MAX_IMAGE_BYTES)
        }

    if (bytes == null) return tooLarge

    return when (
        val validated =
            validateImageContentType(contentType?.withoutParameters(), bytes)
    ) {
        is ContentTypeValidation.Ok ->
            ReadPartResult.Ok(ImagePart(bytes, validated.contentType))

        is ContentTypeValidation.Invalid ->
            ReadPartResult.Invalid(
                ImageValidationError.UnsupportedType(
                    validated.declared,
                ),
            )
    }
}

private suspend fun PartData.FileItem.readAllBytesBounded(
    limit: Long,
): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(READ_BUFFER_BYTES)
    val channel = provider()
    var done = false
    while (!done) {
        val read = channel.readAvailable(buffer, 0, buffer.size)
        when {
            read == -1 -> done = true
            read == 0 -> Unit
            out.size() + read > limit -> return null
            else -> out.write(buffer, 0, read)
        }
    }
    return out.toByteArray()
}

private sealed interface ContentTypeValidation {
    data class Ok(
        val contentType: ContentType,
    ) : ContentTypeValidation

    data class Invalid(
        val declared: ContentType?,
    ) : ContentTypeValidation
}

private fun validateImageContentType(
    declared: ContentType?,
    bytes: ByteArray,
): ContentTypeValidation {
    val image =
        try {
            ImageIO.read(ByteArrayInputStream(bytes))
        } catch (_: IOException) {
            null
        }

    return when {
        image == null -> ContentTypeValidation.Invalid(declared)
        image.width !in 1..MAX_DIMENSION ->
            ContentTypeValidation.Invalid(declared)
        image.height !in 1..MAX_DIMENSION ->
            ContentTypeValidation.Invalid(declared)
        isJpg(bytes) -> ContentTypeValidation.Ok(ContentType.Image.JPEG)
        isPng(bytes) -> ContentTypeValidation.Ok(ContentType.Image.PNG)
        else -> ContentTypeValidation.Invalid(declared)
    }
}

private fun isPng(b: ByteArray) =
    b.size >= PNG_SIGNATURE.size &&
        PNG_SIGNATURE.indices.all { b[it] == PNG_SIGNATURE[it] }

private fun isJpg(b: ByteArray) =
    b.size >= JPG_SIGNATURE.size &&
        JPG_SIGNATURE.indices.all { b[it] == JPG_SIGNATURE[it] }
