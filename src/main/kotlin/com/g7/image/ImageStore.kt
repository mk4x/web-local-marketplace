package com.g7.image

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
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
        dir.createDirectories()

        val target = dir.resolve(newName)
        val tmp = dir.resolve("$newName.tmp")

        try {
            bytes.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            check(Files.size(tmp) == size) { "Size mismatch for $tmp" }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Throwable) {
            try {
                Files.deleteIfExists(tmp)
            } catch (cleanup: Throwable) {
                e.addSuppressed(cleanup)
            }
            throw e
        }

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
        val RELATIVE = Regex(
            "[a-z0-9_]{1,32}/" +
                    "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-" +
                    "[a-f0-9]{4}-[a-f0-9]{12}" +
                    "(\\.[a-z0-9]{1,8})?"
        )
        val EXT = Regex("\\.[A-Za-z0-9]{1,8}")

        fun extensionOf(name: String?): String {
            val raw =
                name?.substringAfterLast('.', missingDelimiterValue = "") ?: ""
            val ext = if (raw.isEmpty()) "" else ".$raw"
            return if (ext.matches(EXT)) ext.lowercase() else ""
        }
    }
}
