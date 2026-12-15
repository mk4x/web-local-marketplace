package com.g7.messaging

import com.g7.messaging.v1.GetConversationsRequest
import com.g7.messaging.v1.GetMessagesRequest
import com.g7.messaging.v1.MarkReadRequest
import com.g7.messaging.v1.Message
import com.g7.messaging.v1.SendMessageRequest
import com.g7.messaging.v1.StartConversationRequest
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.runBlocking
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val databaseContainer =
    PostgreSQLContainer(
        DockerImageName.parse("postgres:18-alpine"),
    ).apply { start() }

class MessagingServiceTest {
    private val buyer = UUID.randomUUID()
    private val seller = UUID.randomUUID()
    private val outsider = UUID.randomUUID()
    private lateinit var database: MessagingDatabase
    private lateinit var service: MessagingService

    @BeforeTest
    fun setUp() {
        database = MessagingDatabase(testDataSource())
        database.migrate()
        call {
            database.connection { connection ->
                connection.createStatement().use { statement ->
                    statement.execute(
                        "truncate messages, conversations cascade",
                    )
                }
            }
        }
        service = MessagingService(database)
    }

    @AfterTest
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun `conversation supports messages unread counts and read marks`() {
        val conversation =
            call {
                service.startConversation(
                    StartConversationRequest
                        .newBuilder()
                        .setListingId(UUID.randomUUID().toString())
                        .setBuyerId(buyer.toString())
                        .setSellerId(seller.toString())
                        .setBody("Is this still available?")
                        .build(),
                )
            }
        assertEquals("Is this still available?", conversation.lastMessage.body)
        assertEquals(0, conversation.unreadCount)

        val sent =
            call {
                service.sendMessage(
                    SendMessageRequest
                        .newBuilder()
                        .setConversationId(conversation.id)
                        .setSenderId(seller.toString())
                        .setBody("Yes, it is.")
                        .build(),
                )
            }
        assertEquals(seller.toString(), sent.senderId)

        val unread =
            call {
                service.getConversations(
                    GetConversationsRequest
                        .newBuilder()
                        .setUserId(buyer.toString())
                        .build(),
                )
            }.conversationsList.single()
        assertEquals(1, unread.unreadCount)

        val read =
            call {
                service.markRead(
                    MarkReadRequest
                        .newBuilder()
                        .setConversationId(conversation.id)
                        .setUserId(buyer.toString())
                        .build(),
                )
            }
        assertEquals(0, read.unreadCount)
    }

    @Test
    fun `message pagination returns newest page and older page`() {
        val conversation = createConversation()
        val first = send(conversation.id, "first")
        val second = send(conversation.id, "second")
        val third = send(conversation.id, "third")

        val newest =
            call {
                service.getMessages(
                    GetMessagesRequest
                        .newBuilder()
                        .setConversationId(conversation.id)
                        .setUserId(seller.toString())
                        .setLimit(2)
                        .build(),
                )
            }.messagesList
        assertEquals(listOf(second.id, third.id), newest.map { it.id })

        val older =
            call {
                service.getMessages(
                    GetMessagesRequest
                        .newBuilder()
                        .setConversationId(conversation.id)
                        .setUserId(seller.toString())
                        .setLimit(2)
                        .setBeforeMessageId(second.id)
                        .build(),
                )
            }.messagesList
        assertEquals(
            listOf(conversation.lastMessage.id, first.id),
            older.map { it.id },
        )
    }

    @Test
    fun `non participants cannot read or send messages`() {
        val conversation = createConversation()

        val sendError =
            assertFailsWith<StatusException> {
                call {
                    service.sendMessage(
                        SendMessageRequest
                            .newBuilder()
                            .setConversationId(conversation.id)
                            .setSenderId(outsider.toString())
                            .setBody("unauthorized")
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.PERMISSION_DENIED, sendError.status.code)

        val readError =
            assertFailsWith<StatusException> {
                call {
                    service.getMessages(
                        GetMessagesRequest
                            .newBuilder()
                            .setConversationId(conversation.id)
                            .setUserId(outsider.toString())
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.PERMISSION_DENIED, readError.status.code)
    }

    @Test
    fun `invalid message bodies are rejected`() {
        val error =
            assertFailsWith<StatusException> {
                call {
                    service.startConversation(
                        StartConversationRequest
                            .newBuilder()
                            .setListingId(UUID.randomUUID().toString())
                            .setBuyerId(buyer.toString())
                            .setSellerId(seller.toString())
                            .setBody(" ")
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.INVALID_ARGUMENT, error.status.code)
    }

    private fun createConversation() =
        call {
            service.startConversation(
                StartConversationRequest
                    .newBuilder()
                    .setListingId(UUID.randomUUID().toString())
                    .setBuyerId(buyer.toString())
                    .setSellerId(seller.toString())
                    .setBody("hello")
                    .build(),
            )
        }

    private fun send(
        conversationId: String,
        body: String,
    ): Message =
        call {
            service.sendMessage(
                SendMessageRequest
                    .newBuilder()
                    .setConversationId(conversationId)
                    .setSenderId(seller.toString())
                    .setBody(body)
                    .build(),
            )
        }

    private fun testDataSource() =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = databaseContainer.jdbcUrl
                username = databaseContainer.username
                password = databaseContainer.password
            },
        )

    private fun <T> call(block: suspend () -> T): T = runBlocking { block() }
}
