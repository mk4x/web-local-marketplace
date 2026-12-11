package com.g7.chat

import com.g7.database.jooq.Tables.LISTINGS
import com.g7.database.jooq.Tables.MESSAGES
import com.g7.database.jooq.tables.Conversations.CONVERSATIONS
import com.g7.database.jooq.tables.pojos.Conversations
import com.g7.database.jooq.tables.pojos.Messages
import org.jooq.DSLContext
import java.time.OffsetDateTime
import java.util.UUID

fun DSLContext.sendMessage(
    conversationId: UUID,
    senderId: UUID,
    body: String,
): Messages =
    insertInto(MESSAGES)
        .set(MESSAGES.CONVERSATION_ID, conversationId)
        .set(MESSAGES.SENDER_ID, senderId)
        .set(MESSAGES.BODY, body)
        .returning()
        .fetchSingleInto(Messages::class.java)

// reuse the conv if buyer has one for this listing
fun DSLContext.startConversation(
    listingId: UUID,
    buyerId: UUID,
    body: String,
): UUID {
    val sellerId =
        select(LISTINGS.SELLER_ID)
            .from(LISTINGS)
            .where(LISTINGS.ID.eq(listingId))
            .fetchSingle()
            .value1()
    val id =
        insertInto(CONVERSATIONS)
            .set(CONVERSATIONS.LISTING_ID, listingId)
            .set(CONVERSATIONS.BUYER_ID, buyerId)
            .set(CONVERSATIONS.SELLER_ID, sellerId)
            .onConflict(CONVERSATIONS.LISTING_ID, CONVERSATIONS.BUYER_ID)
            .doUpdate()
            .set(CONVERSATIONS.LISTING_ID, listingId)
            .returning(CONVERSATIONS.ID)
            .fetchSingle()
            .id
    sendMessage(id, buyerId, body)
    return id
}

fun DSLContext.conversationsFor(userId: UUID): List<Conversations> =
    selectFrom(CONVERSATIONS)
        .where(
            CONVERSATIONS.BUYER_ID
                .eq(
                    userId,
                ).or(CONVERSATIONS.SELLER_ID.eq(userId)),
        ).orderBy(CONVERSATIONS.CREATED_AT.desc())
        .fetchInto(Conversations::class.java)

fun DSLContext.conversation(id: UUID): Conversations? =
    selectFrom(CONVERSATIONS)
        .where(CONVERSATIONS.ID.eq(id))
        .fetchOneInto(Conversations::class.java)

// null if the conv does not exist or you are not in it
fun DSLContext.conversationFor(
    id: UUID,
    userId: UUID,
): Conversations? =
    conversation(id)?.takeIf { it.buyerId == userId || it.sellerId == userId }

fun DSLContext.messagesIn(conversationId: UUID): List<Messages> =
    selectFrom(MESSAGES)
        .where(MESSAGES.CONVERSATION_ID.eq(conversationId))
        .orderBy(MESSAGES.CREATED_AT)
        .fetchInto(Messages::class.java)

// the user has read everything in the conv up to now
fun DSLContext.markRead(
    conv: Conversations,
    userId: UUID,
): Conversations {
    val column =
        if (conv.buyerId == userId) {
            CONVERSATIONS.BUYER_LAST_READ_AT
        } else {
            CONVERSATIONS.SELLER_LAST_READ_AT
        }
    return update(CONVERSATIONS)
        .set(column, OffsetDateTime.now())
        .where(CONVERSATIONS.ID.eq(conv.id))
        .returning()
        .fetchSingleInto(Conversations::class.java)
}
