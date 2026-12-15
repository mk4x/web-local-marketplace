package com.g7.demo

import com.g7.db.Database
import com.g7.image.FileSystemImageStore
import org.flywaydb.core.Flyway
import java.nio.file.Path

fun main() {
    Database().use { database ->
        Flyway.configure().dataSource(database.dataSource).load().migrate()
        if (System.getenv("DEMO_DATA").equals("true", ignoreCase = true)) {
            val imageFolder = System.getenv("IMAGES_DIR") ?: "images"
            val imageStore = FileSystemImageStore(Path.of(imageFolder).toAbsolutePath().normalize())
            seedDemoData(database.dsl, imageStore)
        }
    }
}
