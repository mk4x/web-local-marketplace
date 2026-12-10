package com.g7.graphql

import graphql.ExecutionResult
import graphql.GraphQL
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import org.jooq.DSLContext
import org.reactivestreams.Publisher

internal fun Route.graphQlSocket(
    engine: GraphQL,
    db: DSLContext,
) {
    webSocket("/graphql", protocol = "graphql-transport-ws") {
        val running = mutableMapOf<String, Job>()
        for (frame in incoming) {
            if (frame !is Frame.Text) continue
            val msg = mapper.readTree(frame.readText())
            val id = msg.get("id").asText() ?: ""
            when (msg["type"].asText()) {
                "connection_init" ->
                    send(
                        Frame.Text(
                            mapper.writeValueAsString(
                                (
                                    mapOf(
                                        "type" to "connection_ack",
                                    )
                                ),
                            ),
                        ),
                    )
                "ping" ->
                    send(
                        Frame.Text(
                            mapper.writeValueAsString(
                                (
                                    mapOf(
                                        "type" to "pong",
                                    )
                                ),
                            ),
                        ),
                    )
                "subscribe" -> {
                    val request =
                        mapper.treeToValue(
                            msg["payload"],
                            GraphQlRequest::class.java,
                        )
                    running[id] = launch { subscribe(engine, db, id, request) }
                }
                "complete" -> running.remove(id)?.cancel()
            }
        }
    }
}

private suspend fun DefaultWebSocketServerSession.subscribe(
    engine: GraphQL,
    db: DSLContext,
    id: String,
    request: GraphQlRequest,
) {
    val result = engine.execute(request.toInput(db))
    val events: Publisher<ExecutionResult>? = result.getData()
    if (events == null) { // bad query, send the errors back
        send(
            Frame.Text(
                mapper.writeValueAsString(
                    (
                        mapOf(
                            "type" to "error",
                            "id" to id,
                            "payload" to
                                result.errors.map {
                                    it
                                        .toSpecification()
                                },
                        )
                    ),
                ),
            ),
        )
        return
    }
    events.asFlow().collect {
        send(
            Frame.Text(
                mapper.writeValueAsString(
                    (
                        mapOf(
                            "type" to "next",
                            "id" to id,
                            "payload" to it.toSpecification(),
                        )
                    ),
                ),
            ),
        )
    }
}
