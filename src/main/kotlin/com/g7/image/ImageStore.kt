package com.g7.image

import java.io.InputStream
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.outputStream

interface ImageStore {
    fun save(
        folder: String,
        oldName: String?,
        bytes: InputStream,
        size: Long,
    ): String

    fun resolve(relativePath: String): Path?

    val root: Path
}

// Images written to root/folder/uuid.extension
class FileSystemImageStore(
    override val root: Path,
) : ImageStore {
    init {
        root.createDirectories()
    }

    override fun save(
        folder: String,
        oldName: String?,
        bytes: InputStream,
        size: Long,
    ): String {
        require(folder.matches(FOLDER)) { "Invalid folder $folder" }
        val extension = extensionOf(oldName)
        val newName = UUID.randomUUID().toString() + extension
        val dir = root.resolve(folder)

        // Only create if it doesn't already exist
        if (!Files.exists(dir)) {
            try {
                Files.createDirectories(dir)
            } catch (e: AccessDeniedException) {
                throw IllegalStateException(
                    "Cannot write to image directory: $dir. Check permissions.",
                    e,
                )
            }
        }
        val target = dir.resolve(newName)

        bytes.use { input ->
            target.outputStream().use { input.copyTo(it) }
        }

        check(Files.size(target) == size) { "Size mismatch for $target" }

        return "$folder/$newName"
    }

    override fun resolve(relativePath: String): Path? =
        if (!relativePath.matches(RELATIVE)) {
            null
        } else {
            root
                .resolve(relativePath)
                .normalize()
                .takeIf { it.startsWith(root) && Files.isRegularFile(it) }
        }

    private companion object {
        val FOLDER = Regex("[a-z0-9_]{1,32}")
        val RELATIVE = Regex("[a-z0-9_]{1,32}/[A-Za-z0-9._-]{1,128}")
        val EXT = Regex("\\.[A-Za-z0-9]{1,8}")

        fun extensionOf(name: String?): String {
            val raw =
                name?.substringAfterLast('.', missingDelimiterValue = "") ?: ""
            val ext = if (raw.isEmpty()) "" else ".$raw"
            return if (ext.matches(EXT)) ext.lowercase() else ""
        }
    }
}
