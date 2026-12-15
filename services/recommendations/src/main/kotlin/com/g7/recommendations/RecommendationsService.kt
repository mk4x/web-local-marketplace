package com.g7.recommendations

import com.g7.recommendations.v1.RecommendationsServiceGrpcKt
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Server
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection

private const val DEFAULT_PORT = 50054

fun main() {
    val database = RecommendationsDatabase(configuredDataSource())
    val port =
        System.getenv("PORT")?.toIntOrNull()
            ?: DEFAULT_PORT
    val server: Server =
        NettyServerBuilder
            .forPort(port)
            .addService(RecommendationsService(database))
            .build()
            .start()

    Runtime.getRuntime().addShutdownHook(
        Thread {
            server.shutdown()
            database.close()
        },
    )
    server.awaitTermination()
}

class RecommendationsService(
    private val database: RecommendationsDatabase,
) : RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineImplBase()

class RecommendationsDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    suspend fun <T> connection(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) { dataSource.connection.use(block) }

    override fun close() = dataSource.close()
}

private fun configuredDataSource(): HikariDataSource =
    HikariDataSource(
        HikariConfig().apply {
            jdbcUrl =
                System.getenv("DB_URL")
                    ?: "jdbc:postgresql://localhost:5432/app"
            username = System.getenv("DB_USER") ?: "app"
            password = System.getenv("DB_PASSWORD") ?: "app"
        },
    )
