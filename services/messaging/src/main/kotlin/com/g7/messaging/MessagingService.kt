@file:Suppress(
    "CyclomaticComplexMethod",
    "LongMethod",
    "MagicNumber",
    "TooGenericExceptionCaught",
    "TooManyFunctions",
)

package com.g7.messaging

import com.g7.chat.insertReview
import com.g7.chat.reputationFor
import com.g7.chat.reviewFor
import com.g7.database.jooq.tables.pojos.ConversationReviews
import com.g7.messaging.v1.Conversation
import com.g7.messaging.v1.GetConversationRequest
import com.g7.messaging.v1.GetConversationsRequest
import com.g7.messaging.v1.GetConversationsResponse
import com.g7.messaging.v1.GetMessagesRequest
import com.g7.messaging.v1.GetMessagesResponse
import com.g7.messaging.v1.GetReputationRequest
import com.g7.messaging.v1.MarkReadRequest
import com.g7.messaging.v1.Message
import com.g7.messaging.v1.MessagingServiceGrpcKt
import com.g7.messaging.v1.Reputation
import com.g7.messaging.v1.Review
import com.g7.messaging.v1.SendMessageRequest
import com.g7.messaging.v1.StartConversationRequest
import com.g7.messaging.v1.SubmitReviewRequest
import com.google.protobuf.Timestamp
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import java.sql.Connection
import java.time.OffsetDateTime
import java.util.UUID

private const val DEFAULT_PORT = 50053
private const val MAX_MESSAGE_LENGTH = 2_000
private const val DEFAULT_PAGE_SIZE = 50
private const val MAX_PAGE_SIZE = 100

fun main() {
    val database = MessagingDatabase(configuredDataSource())
    val port = System.getenv("PORT")?.toIntOrNull() ?: DEFAULT_PORT
    val server: Server =
        NettyServerBuilder
            .forPort(port)
            .addService(MessagingService(database))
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

class MessagingService(
    private val database: MessagingDatabase,
) : MessagingServiceGrpcKt.MessagingServiceCoroutineImplBase() {
    override suspend fun startConversation(
        request: StartConversationRequest,
    ): Conversation =
        database.transaction { connection ->
            val listingId = parseUuid(request.listingId, "listing id")
            val buyerId = parseUuid(request.buyerId, "buyer id")
            val sellerId = requireListingStatus(listingId, "active", connection)
            if (request.sellerId.isNotEmpty() &&
                sellerId.toString() != request.sellerId
            ) {
                fail(
                    Status.PERMISSION_DENIED,
                    "Listing conversation has a different seller",
                )
            }
            if (sellerId ==
                buyerId
            ) {
                fail(Status.INVALID_ARGUMENT, "Cannot message yourself")
            }
            requireBody(request.body)
            connection
                .prepareStatement(
                    """
                        INSERT INTO conversations (
                            listing_id,
                            buyer_id,
                            seller_id
                        ) VALUES (?, ?, ?)
                        ON CONFLICT (listing_id, buyer_id) DO NOTHING
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, listingId)
                    statement.setObject(2, buyerId)
                    statement.setObject(3, sellerId)
                    statement.executeUpdate()
                }
            val conversationId =
                conversationIdFor(listingId, buyerId, connection)
            val conversation = conversationRow(conversationId, connection)
            if (conversation.sellerId != sellerId) {
                fail(
                    Status.PERMISSION_DENIED,
                    "Listing conversation has a different seller",
                )
            }
            val message =
                insertMessage(conversationId, buyerId, request.body, connection)
            conversationForUser(
                conversationId,
                buyerId,
                connection,
            ).toBuilder().setLastMessage(message).build()
        }

    override suspend fun sendMessage(request: SendMessageRequest): Message =
        database.transaction { connection ->
            val conversationId =
                parseUuid(request.conversationId, "conversation id")
            val senderId = parseUuid(request.senderId, "sender id")
            requireBody(request.body)
            requireParticipant(conversationId, senderId, connection)
            requireListingStatus(
                conversationRow(conversationId, connection).listingId,
                "active",
                connection,
            )
            insertMessage(conversationId, senderId, request.body, connection)
        }

    override suspend fun getConversation(
        request: GetConversationRequest,
    ): Conversation =
        database.connection { connection ->
            conversationForUser(
                parseUuid(request.conversationId, "conversation id"),
                parseUuid(request.userId, "user id"),
                connection,
            )
        }

    override suspend fun submitReview(request: SubmitReviewRequest): Review =
        database.transaction { connection ->
            val id = parseUuid(request.conversationId, "conversation id")
            val userId = parseUuid(request.userId, "user id")
            requireParticipant(id, userId, connection)
            requireListingStatus(
                conversationRow(id, connection).listingId,
                "sold",
                connection,
            )
            val review =
                connection.dsl().insertReview(id, userId, request.thumbsUp)
                    ?: fail(Status.ALREADY_EXISTS, "Already reviewed")
            review.toProto()
        }

    override suspend fun getReputation(
        request: GetReputationRequest,
    ): Reputation =
        database.connection { connection ->
            val score =
                connection.dsl().reputationFor(
                    parseUuid(request.userId, "user id"),
                )
            Reputation
                .newBuilder()
                .setUp(score.up)
                .setDown(score.down)
                .build()
        }

    override suspend fun getConversations(
        request: GetConversationsRequest,
    ): GetConversationsResponse =
        database.connection { connection ->
            val userId = parseUuid(request.userId, "user id")
            val response = GetConversationsResponse.newBuilder()
            connection
                .prepareStatement(
                    """
                        SELECT id
                        FROM conversations
                        WHERE buyer_id = ? OR seller_id = ?
                        ORDER BY created_at DESC, id DESC
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, userId)
                    statement.setObject(2, userId)
                    statement.executeQuery().use { result ->
                        while (result.next()) {
                            response.addConversations(
                                conversationForUser(
                                    result.getObject("id", UUID::class.java),
                                    userId,
                                    connection,
                                ),
                            )
                        }
                    }
                }
            response.build()
        }

    override suspend fun getMessages(
        request: GetMessagesRequest,
    ): GetMessagesResponse =
        database.connection { connection ->
            val conversationId =
                parseUuid(request.conversationId, "conversation id")
            val userId =
                participantFor(
                    conversationId,
                    connection,
                    parseUuid(request.userId, "user id"),
                )
            val limit =
                request.limit.coerceIn(1, MAX_PAGE_SIZE).let {
                    if (request.limit == 0) DEFAULT_PAGE_SIZE else it
                }
            val cursor =
                if (request.hasBeforeMessageId()) {
                    messageCursor(
                        parseUuid(request.beforeMessageId, "before message id"),
                        conversationId,
                        connection,
                    )
                        ?: return@connection GetMessagesResponse
                            .getDefaultInstance()
                } else {
                    null
                }
            val messages =
                if (cursor == null) {
                    connection
                        .prepareStatement(
                            """
                                SELECT
                                    id,
                                    conversation_id,
                                    sender_id,
                                    body,
                                    created_at
                                FROM messages
                                WHERE conversation_id = ?
                                ORDER BY created_at DESC, id DESC
                                LIMIT ?
                            """.trimIndent(),
                        ).use { statement ->
                            statement.setObject(1, conversationId)
                            statement.setInt(2, limit)
                            statement.executeQuery().use { result ->
                                buildList {
                                    while (result.next()) {
                                        add(
                                            result.toMessage(),
                                        )
                                    }
                                }.asReversed()
                            }
                        }
                } else {
                    connection
                        .prepareStatement(
                            """
                                SELECT
                                    id,
                                    conversation_id,
                                    sender_id,
                                    body,
                                    created_at
                                FROM messages
                                WHERE conversation_id = ?
                                    AND (created_at, id) < (?, ?)
                                ORDER BY created_at DESC, id DESC
                                LIMIT ?
                            """.trimIndent(),
                        ).use { statement ->
                            statement.setObject(1, conversationId)
                            statement.setObject(2, cursor.createdAt)
                            statement.setObject(3, cursor.id)
                            statement.setInt(4, limit)
                            statement.executeQuery().use { result ->
                                buildList {
                                    while (result.next()) {
                                        add(
                                            result.toMessage(),
                                        )
                                    }
                                }.asReversed()
                            }
                        }
                }
            GetMessagesResponse.newBuilder().addAllMessages(messages).build()
        }

    override suspend fun markRead(request: MarkReadRequest): Conversation =
        database.transaction { connection ->
            val conversationId =
                parseUuid(request.conversationId, "conversation id")
            val userId = parseUuid(request.userId, "user id")
            val conversation = conversationRow(conversationId, connection)
            val column =
                when (userId) {
                    conversation.buyerId -> "buyer_last_read_at"
                    conversation.sellerId -> "seller_last_read_at"
                    else ->
                        fail(
                            Status.PERMISSION_DENIED,
                            "User is not a conversation participant",
                        )
                }
            connection
                .prepareStatement(
                    """
                        UPDATE conversations
                        SET $column = clock_timestamp()
                        WHERE id = ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, conversationId)
                    statement.executeUpdate()
                }
            conversationForUser(conversationId, userId, connection)
        }
}

class MessagingDatabase(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    suspend fun <T> connection(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) { dataSource.connection.use(block) }

    suspend fun <T> transaction(block: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            dataSource.connection.use { connection ->
                connection.autoCommit = false
                try {
                    block(connection).also { connection.commit() }
                } catch (error: Throwable) {
                    connection.rollback()
                    throw error
                }
            }
        }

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

private data class ConversationRow(
    val id: UUID,
    val listingId: UUID,
    val buyerId: UUID,
    val sellerId: UUID,
)

private data class MessageCursor(
    val id: UUID,
    val createdAt: OffsetDateTime,
)

private fun conversationIdFor(
    listingId: UUID,
    buyerId: UUID,
    connection: Connection,
): UUID =
    connection
        .prepareStatement(
            """
                SELECT id
                FROM conversations
                WHERE listing_id = ? AND buyer_id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, listingId)
            statement.setObject(2, buyerId)
            statement.executeQuery().use { result ->
                if (!result.next()) {
                    fail(
                        Status.INTERNAL,
                        "Conversation was not created",
                    )
                }
                result.getObject("id", UUID::class.java)
            }
        }

private fun conversationRow(
    id: UUID,
    connection: Connection,
): ConversationRow =
    connection
        .prepareStatement(
            """
                SELECT
                    id,
                    listing_id,
                    buyer_id,
                    seller_id
                FROM conversations
                WHERE id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, id)
            statement.executeQuery().use { result ->
                if (!result.next()) {
                    fail(
                        Status.NOT_FOUND,
                        "Conversation was not found",
                    )
                }
                ConversationRow(
                    id = result.getObject("id", UUID::class.java),
                    listingId =
                        result.getObject(
                            "listing_id",
                            UUID::class.java,
                        ),
                    buyerId =
                        result.getObject(
                            "buyer_id",
                            UUID::class.java,
                        ),
                    sellerId = result.getObject("seller_id", UUID::class.java),
                )
            }
        }

private fun conversationForUser(
    id: UUID,
    userId: UUID,
    connection: Connection,
): Conversation {
    val row = conversationRow(id, connection)
    if (userId != row.buyerId && userId != row.sellerId) {
        fail(Status.PERMISSION_DENIED, "User is not a conversation participant")
    }
    val otherReadColumn =
        if (userId ==
            row.buyerId
        ) {
            "seller_last_read_at"
        } else {
            "buyer_last_read_at"
        }
    val ownReadColumn =
        if (userId ==
            row.buyerId
        ) {
            "buyer_last_read_at"
        } else {
            "seller_last_read_at"
        }
    val reads =
        connection
            .prepareStatement(
                """
                    SELECT
                        $otherReadColumn AS other_read_at,
                        $ownReadColumn AS own_read_at
                    FROM conversations
                    WHERE id = ?
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, id)
                statement.executeQuery().use { result ->
                    result.next()
                    result.getObject(
                        "other_read_at",
                        OffsetDateTime::class.java,
                    ) to
                        result.getObject(
                            "own_read_at",
                            OffsetDateTime::class.java,
                        )
                }
            }
    val lastMessage =
        connection
            .prepareStatement(
                """
                    SELECT
                        id,
                        conversation_id,
                        sender_id,
                        body,
                        created_at
                    FROM messages
                    WHERE conversation_id = ?
                    ORDER BY created_at DESC, id DESC
                    LIMIT 1
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, id)
                statement.executeQuery().use { result ->
                    if (result.next()) result.toMessage() else null
                }
            }
    val unread =
        if (reads.second == null) {
            connection
                .prepareStatement(
                    """
                        SELECT count(*)
                        FROM messages
                        WHERE conversation_id = ?
                            AND sender_id <> ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, id)
                    statement.setObject(2, userId)
                    statement.executeQuery().use { result ->
                        result.next()
                        result.getInt(1)
                    }
                }
        } else {
            connection
                .prepareStatement(
                    """
                        SELECT count(*)
                        FROM messages
                        WHERE conversation_id = ?
                            AND sender_id <> ?
                            AND created_at > ?
                    """.trimIndent(),
                ).use { statement ->
                    statement.setObject(1, id)
                    statement.setObject(2, userId)
                    statement.setObject(3, reads.second)
                    statement.executeQuery().use { result ->
                        result.next()
                        result.getInt(1)
                    }
                }
        }
    return Conversation
        .newBuilder()
        .setId(row.id.toString())
        .setListingId(row.listingId.toString())
        .setBuyerId(row.buyerId.toString())
        .setSellerId(row.sellerId.toString())
        .apply { lastMessage?.let(::setLastMessage) }
        .apply { reads.first?.let { setOtherLastReadAt(it.toTimestamp()) } }
        .setUnreadCount(unread)
        .apply {
            connection
                .dsl()
                .reviewFor(
                    id,
                    userId,
                )?.let { setMyReview(it.toProto()) }
        }.build()
}

private fun participantFor(
    id: UUID,
    connection: Connection,
    userId: UUID,
): UUID {
    val row = conversationRow(id, connection)
    if (userId != row.buyerId && userId != row.sellerId) {
        fail(Status.PERMISSION_DENIED, "User is not a conversation participant")
    }
    return userId
}

private fun requireParticipant(
    id: UUID,
    userId: UUID,
    connection: Connection,
) {
    participantFor(id, connection, userId)
}

private fun insertMessage(
    conversationId: UUID,
    senderId: UUID,
    body: String,
    connection: Connection,
): Message {
    connection.dsl().fetchOne(
        "select id from conversations where id = ? for update",
        conversationId,
    )
    return connection
        .prepareStatement(
            """
                INSERT INTO messages (
                    conversation_id,
                    sender_id,
                    body,
                    created_at
                ) VALUES (?, ?, ?, clock_timestamp())
                RETURNING id, created_at
            """.trimIndent(),
        ).use { statement ->
            statement.setObject(1, conversationId)
            statement.setObject(2, senderId)
            statement.setString(3, body)
            statement.executeQuery().use { result ->
                if (!result.next()) {
                    fail(
                        Status.INTERNAL,
                        "Message was not created",
                    )
                }
                Message
                    .newBuilder()
                    .setId(result.getObject("id", UUID::class.java).toString())
                    .setConversationId(conversationId.toString())
                    .setSenderId(senderId.toString())
                    .setBody(body)
                    .setCreatedAt(
                        result
                            .getObject(
                                "created_at",
                                OffsetDateTime::class.java,
                            ).toTimestamp(),
                    ).build()
            }
        }
}

private fun messageCursor(
    id: UUID,
    conversationId: UUID,
    connection: Connection,
): MessageCursor? =
    connection
        .prepareStatement(
            """
                SELECT id, created_at
                FROM messages
                WHERE id = ? AND conversation_id = ?
            """.trimIndent(),
        ).use {
            it.setObject(1, id)
            it.setObject(2, conversationId)
            it.executeQuery().use { result ->
                if (!result.next()) return null
                MessageCursor(
                    id,
                    result.getObject("created_at", OffsetDateTime::class.java),
                )
            }
        }

private fun java.sql.ResultSet.toMessage(): Message =
    Message
        .newBuilder()
        .setId(getObject("id", UUID::class.java).toString())
        .setConversationId(
            getObject("conversation_id", UUID::class.java).toString(),
        ).setSenderId(getObject("sender_id", UUID::class.java).toString())
        .setBody(getString("body"))
        .setCreatedAt(
            getObject("created_at", OffsetDateTime::class.java).toTimestamp(),
        ).build()

private fun OffsetDateTime.toTimestamp(): Timestamp =
    Timestamp
        .newBuilder()
        .setSeconds(toEpochSecond())
        .setNanos(nano)
        .build()

private fun parseUuid(
    value: String,
    label: String,
): UUID =
    runCatching {
        UUID.fromString(value)
    }.getOrElse { fail(Status.INVALID_ARGUMENT, "Invalid $label") }

private fun requireBody(body: String) {
    if (body.isBlank() ||
        body.codePointCount(0, body.length) > MAX_MESSAGE_LENGTH
    ) {
        fail(
            Status.INVALID_ARGUMENT,
            "Message body must contain 1-$MAX_MESSAGE_LENGTH characters",
        )
    }
}

private fun fail(
    status: Status,
    message: String,
): Nothing = throw StatusException(status.withDescription(message))

private fun Connection.dsl() = DSL.using(this, SQLDialect.POSTGRES)

private fun requireListingStatus(
    id: UUID,
    status: String,
    connection: Connection,
): UUID {
    val result =
        connection.dsl().fetchOne(
            "select seller_id, status::text from listings_current where listing_id = ? for share",
            id,
        ) ?: fail(Status.NOT_FOUND, "Listing was not found")
    if (result.get(1, String::class.java) != status) {
        fail(Status.FAILED_PRECONDITION, "Listing is not $status")
    }
    return result.get(0, UUID::class.java)
}

private fun ConversationReviews.toProto(): Review =
    Review
        .newBuilder()
        .setConversationId(conversationId.toString())
        .setReviewerId(reviewerId.toString())
        .setThumbsUp(thumbsUp)
        .setCreatedAt(createdAt.toTimestamp())
        .build()
