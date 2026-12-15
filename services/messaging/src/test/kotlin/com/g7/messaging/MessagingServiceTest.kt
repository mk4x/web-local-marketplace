package com.g7.messaging

import com.g7.TestDb
import com.g7.database.jooq.enums.ListingStatus
import com.g7.db.types.CategoryPath
import com.g7.db.types.EmailAddress
import com.g7.listing.ListingEdit
import com.g7.listing.NewListing
import com.g7.listing.createListings
import com.g7.listing.editListings
import com.g7.messaging.v1.GetConversationsRequest
import com.g7.messaging.v1.GetMessagesRequest
import com.g7.messaging.v1.GetReputationRequest
import com.g7.messaging.v1.MarkReadRequest
import com.g7.messaging.v1.Message
import com.g7.messaging.v1.SendMessageRequest
import com.g7.messaging.v1.StartConversationRequest
import com.g7.messaging.v1.SubmitReviewRequest
import com.g7.user.NewUser
import com.g7.user.createUsers
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MessagingServiceTest {
    private val buyer = UUID.randomUUID()
    private val seller = UUID.randomUUID()
    private val outsider = UUID.randomUUID()
    private val listing = UUID.randomUUID()
    private lateinit var database: MessagingDatabase
    private lateinit var service: MessagingService

    @BeforeTest
    fun setUp() {
        database = MessagingDatabase(testDataSource())
        TestDb.reset()
        TestDb.dsl.createUsers(
            listOf(
                NewUser(EmailAddress("buyer@example.com"), "Buyer", id = buyer),
                NewUser(
                    EmailAddress("seller@example.com"),
                    "Seller",
                    id = seller,
                ),
            ),
        )
        TestDb.dsl.createListings(
            listOf(
                NewListing(
                    seller,
                    "Test bicycle",
                    CategoryPath.parse("vehicles.bikes"),
                    10.4,
                    55.39,
                    "Odense",
                    id = listing,
                ),
            ),
        )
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
                        .setListingId(listing.toString())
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
                            .setListingId(listing.toString())
                            .setBuyerId(buyer.toString())
                            .setSellerId(seller.toString())
                            .setBody(" ")
                            .build(),
                    )
                }
            }
        assertEquals(Status.Code.INVALID_ARGUMENT, error.status.code)
    }

    @Test
    fun `sold listings accept one review and reject messages`() {
        val conversation = createConversation()
        val review =
            SubmitReviewRequest
                .newBuilder()
                .setConversationId(conversation.id)
                .setUserId(buyer.toString())
                .setThumbsUp(true)
                .build()

        fun submit() = call { service.submitReview(review) }
        val open = assertFailsWith<StatusException> { submit() }
        assertEquals(Status.Code.FAILED_PRECONDITION, open.status.code)
        TestDb.dsl.editListings(
            listOf(
                ListingEdit(
                    listing,
                    seller,
                    1,
                    "Sold",
                    status = ListingStatus.sold,
                ),
            ),
        )

        val closed =
            assertFailsWith<StatusException> {
                send(
                    conversation.id,
                    "Still for sale?",
                )
            }
        assertEquals(Status.Code.FAILED_PRECONDITION, closed.status.code)
        val submitted = submit()
        assertEquals(buyer.toString(), submitted.reviewerId)
        val duplicate = assertFailsWith<StatusException> { submit() }
        assertEquals(Status.Code.ALREADY_EXISTS, duplicate.status.code)

        val score =
            call {
                service.getReputation(
                    GetReputationRequest
                        .newBuilder()
                        .setUserId(
                            seller.toString(),
                        ).build(),
                )
            }
        assertEquals(1, score.up)
        assertEquals(0, score.down)
    }

    private fun createConversation() =
        call {
            service.startConversation(
                StartConversationRequest
                    .newBuilder()
                    .setListingId(listing.toString())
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
                jdbcUrl = TestDb.container.jdbcUrl
                username = TestDb.container.username
                password = TestDb.container.password
            },
        )

    private fun <T> call(block: suspend () -> T): T = runBlocking { block() }
}
