package com.g7.image

import io.ktor.http.ContentType
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.outputStream

@JvmInline
value class ImageFolder private constructor(
    val value: String,
) {
    companion object {
        private val PATTERN = Regex("[a-z0-9_]{1,32}")

        fun parse(raw: String): ImageFolder? =
            if (raw.matches(PATTERN)) ImageFolder(raw) else null
    }
}

interface ImageStore {
    fun save(
        folder: ImageFolder,
        contentType: ContentType,
        bytes: InputStream,
        size: Long,
    ): String

    fun open(key: String): InputStream?

    fun delete(key: String): DeleteResult
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult

    data object NotFound : DeleteResult

    data class Failed(
        val cause: Throwable,
    ) : DeleteResult
}

// Images written to root/folder/uuid.extension
class FileSystemImageStore(
    val root: Path,
) : ImageStore {
    init {
        root.createDirectories()
    }

    override fun save(
        folder: ImageFolder,
        contentType: ContentType,
        bytes: InputStream,
        size: Long,
    ): String {
        val extension =
            when (contentType) {
                ContentType.Image.JPEG -> ".jpg"
                ContentType.Image.PNG -> ".png"
                else -> throw IllegalArgumentException("Unsupported type")
            }
        val newName = UUID.randomUUID().toString() + extension
        val dir = root.resolve(folder.value)
        dir.createDirectories()

        val target = dir.resolve(newName)
        val tmp = dir.resolve("$newName.tmp")

        try {
            bytes.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            check(Files.size(tmp) == size) {
                "Size mismatch for $tmp"
            }
            Files.move(
                tmp,
                target,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: IOException) {
            deleteQuietly(tmp, e)
            throw e
        } catch (e: IllegalStateException) {
            deleteQuietly(tmp, e)
            throw e
        }

        return "${folder.value}/$newName"
    }

    override fun open(key: String): InputStream? {
        val path = resolveKey(key) ?: return null
        return try {
            Files.newInputStream(path)
        } catch (_: IOException) {
            null
        }
    }

    override fun delete(key: String): DeleteResult {
        val path = resolveKey(key) ?: return DeleteResult.NotFound
        return try {
            if (Files.deleteIfExists(path)) {
                DeleteResult.Deleted
            } else {
                DeleteResult.NotFound
            }
        } catch (e: IOException) {
            DeleteResult.Failed(e)
        }
    }

    private fun resolveKey(key: String): Path? {
        if (!key.matches(RELATIVE)) return null
        val path = root.resolve(key).normalize()
        return path.takeIf {
            it.startsWith(root) &&
                Files.isRegularFile(it)
        }
    }

    private fun deleteQuietly(
        path: Path,
        primary: Throwable,
    ) {
        try {
            Files.deleteIfExists(path)
        } catch (cleanup: IOException) {
            primary.addSuppressed(cleanup)
        }
    }

    private companion object {
        val RELATIVE =
            Regex(
                "[a-z0-9_]{1,32}/" +
                    "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-" +
                    "[a-f0-9]{4}-[a-f0-9]{12}" +
                    "(\\.[a-z0-9]{1,8})?",
            )
    }
}
