package com.g7.graphql

import com.fasterxml.jackson.databind.JsonNode
import com.g7.accounts.v1.AccountsServiceGrpcKt.AccountsServiceCoroutineStub
import com.g7.auth.appPrincipal
import com.g7.catalog.v1.CatalogServiceGrpcKt.CatalogServiceCoroutineStub
import graphql.ExecutionResult
import graphql.GraphQL
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

private const val INVALID_MESSAGE = 4400
private const val UNAUTHORIZED = 4401
private const val DUPLICATE_OPERATION = 4409
private const val DUPLICATE_INIT = 4429
private val log = LoggerFactory.getLogger("graphql.websocket")

internal fun Route.graphQlSocket(
    engine: GraphQL,
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
) {
    webSocket("/graphql", protocol = "graphql-transport-ws") {
        val operations =
            SocketOperations(this) { id, request ->
                runOperation(engine, accounts, catalog, id, request)
            }
        var initialized = false
        try {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val message =
                    runCatching {
                        mapper.readTree(
                            frame.readText(),
                        )
                    }.getOrNull()
                when (message?.get("type")?.asText()) {
                    "connection_init" -> {
                        if (initialized) {
                            return@webSocket protocolClose(
                                DUPLICATE_INIT,
                                "Duplicate init",
                            )
                        }
                        initialized = true
                        sendJson(mapOf("type" to "connection_ack"))
                    }
                    "ping" ->
                        sendJson(
                            mapOf(
                                "type" to "pong",
                                "payload" to message["payload"],
                            ),
                        )
                    "pong" -> Unit
                    "complete" -> operations.complete(message)
                    "subscribe" -> {
                        if (!initialized) {
                            return@webSocket protocolClose(
                                UNAUTHORIZED,
                                "Initialize first",
                            )
                        }
                        if (!operations.start(message)) return@webSocket
                    }
                    else -> return@webSocket protocolClose(
                        INVALID_MESSAGE,
                        "Invalid message",
                    )
                }
            }
        } finally {
            operations.close()
        }
    }
}

private suspend fun DefaultWebSocketServerSession.protocolClose(
    code: Int,
    reason: String,
) = close(CloseReason(code.toShort(), reason))

private class SocketOperations(
    private val session: DefaultWebSocketServerSession,
    private val execute: suspend (String, GraphQlRequest) -> Unit,
) : AutoCloseable {
    private val running = ConcurrentHashMap<String, Job>()

    suspend fun start(message: JsonNode): Boolean {
        val id = message.operationId()
        val request =
            runCatching {
                mapper.treeToValue(
                    message["payload"],
                    GraphQlRequest::class.java,
                )
            }.getOrNull()
        if (id.isNullOrEmpty() || request == null) {
            session.protocolClose(INVALID_MESSAGE, "Invalid subscription")
        } else if (running.containsKey(id)) {
            session.protocolClose(DUPLICATE_OPERATION, "Duplicate operation")
        } else {
            val job =
                session.launch(
                    start = CoroutineStart.LAZY,
                ) { execute(id, request) }
            running[id] = job
            job.invokeOnCompletion { running.remove(id, job) }
            job.start()
            return true
        }
        return false
    }

    fun complete(message: JsonNode) {
        message.operationId()?.let { running.remove(it)?.cancel() }
    }

    override fun close() {
        running.values.forEach { it.cancel() }
    }

    private fun JsonNode.operationId(): String? =
        get("id")?.takeIf { it.isTextual }?.asText()
}

@Suppress("TooGenericExceptionCaught")
private suspend fun DefaultWebSocketServerSession.runOperation(
    engine: GraphQL,
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    id: String,
    request: GraphQlRequest,
) {
    try {
        subscribe(engine, accounts, catalog, id, request)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        log.error("WebSocket operation failed", error)
        sendOperation(id, "error", listOf(mapOf("message" to "Internal error")))
    }
}

private suspend fun DefaultWebSocketServerSession.subscribe(
    engine: GraphQL,
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    id: String,
    request: GraphQlRequest,
) {
    val result =
        engine
            .executeAsync(
                request.toInput(accounts, catalog, call.appPrincipal(accounts)),
            ).await()
    when (val data = result.getData<Any>()) {
        is Publisher<*> ->
            data.asFlow().collect {
                sendOperation(
                    id,
                    "next",
                    (it as ExecutionResult).toSpecification(),
                )
            }
        null -> {
            sendOperation(
                id,
                "error",
                result.errors.map { it.toSpecification() },
            )
            return
        }
        else -> sendOperation(id, "next", result.toSpecification())
    }
    sendJson(mapOf("type" to "complete", "id" to id))
}

private suspend fun DefaultWebSocketServerSession.sendOperation(
    id: String,
    type: String,
    payload: Any,
) = sendJson(mapOf("type" to type, "id" to id, "payload" to payload))

private suspend fun DefaultWebSocketServerSession.sendJson(body: Any) =
    send(Frame.Text(mapper.writeValueAsString(body)))
