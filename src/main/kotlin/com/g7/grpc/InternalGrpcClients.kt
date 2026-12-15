@file:Suppress("MagicNumber")

package com.g7.grpc

import com.g7.accounts.v1.AccountsServiceGrpcKt
import com.g7.catalog.v1.CatalogServiceGrpcKt
import com.g7.messaging.v1.MessagingServiceGrpcKt
import com.g7.recommendations.v1.RecommendationsServiceGrpcKt
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder

data class InternalServiceEndpoints(
    val accounts: String =
        address(
            "ACCOUNTS_SERVICE_HOST",
            "accounts",
            "ACCOUNTS_SERVICE_PORT",
            50051,
        ),
    val messaging: String =
        address(
            "MESSAGING_SERVICE_HOST",
            "messaging",
            "MESSAGING_SERVICE_PORT",
            50053,
        ),
    val catalog: String =
        address(
            "CATALOG_SERVICE_HOST",
            "catalog",
            "CATALOG_SERVICE_PORT",
            50052,
        ),
    val recommendations: String =
        address(
            "RECOMMENDATIONS_SERVICE_HOST",
            "recommendations",
            "RECOMMENDATIONS_SERVICE_PORT",
            50054,
        ),
) {
    private companion object {
        fun address(
            hostName: String,
            defaultHost: String,
            portName: String,
            defaultPort: Int,
        ): String =
            "${
                System.getenv(
                    hostName,
                ) ?: defaultHost
            }:${port(portName, defaultPort)}"

        fun port(
            name: String,
            default: Int,
        ): Int = System.getenv(name)?.toIntOrNull() ?: default
    }
}

class InternalGrpcClients(
    endpoints: InternalServiceEndpoints = InternalServiceEndpoints(),
) : AutoCloseable {
    private val channels =
        listOf(
            channel(endpoints.accounts),
            channel(endpoints.catalog),
            channel(endpoints.messaging),
            channel(endpoints.recommendations),
        )

    val accounts: AccountsServiceGrpcKt.AccountsServiceCoroutineStub =
        AccountsServiceGrpcKt.AccountsServiceCoroutineStub(
            channels[0],
        )

    val catalog: CatalogServiceGrpcKt.CatalogServiceCoroutineStub =
        CatalogServiceGrpcKt.CatalogServiceCoroutineStub(channels[1])

    val messaging: MessagingServiceGrpcKt.MessagingServiceCoroutineStub =
        MessagingServiceGrpcKt.MessagingServiceCoroutineStub(
            channels[2],
        )
    val recommendations:
        RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineStub =
        RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineStub(
            channels[3],
        )

    override fun close() {
        channels.forEach(ManagedChannel::shutdown)
    }

    private companion object {
        fun channel(address: String): ManagedChannel {
            val separator = address.lastIndexOf(':')
            require(
                separator > 0,
            ) { "Internal gRPC endpoint must be host:port: $address" }
            return ManagedChannelBuilder
                .forAddress(
                    address.substring(0, separator),
                    address
                        .substring(
                            separator + 1,
                        ).toInt(),
                ).usePlaintext()
                .build()
        }
    }
}
