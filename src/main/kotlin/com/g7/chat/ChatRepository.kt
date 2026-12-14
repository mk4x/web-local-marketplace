@file:Suppress("TooManyFunctions")

package com.g7.chat

import com.g7.database.jooq.Tables.CONVERSATION_REVIEWS
import com.g7.database.jooq.Tables.LISTINGS
import com.g7.database.jooq.Tables.LISTINGS_CURRENT
import com.g7.database.jooq.Tables.MESSAGES
import com.g7.database.jooq.enums.ListingStatus
import com.g7.database.jooq.tables.Conversations.CONVERSATIONS
import com.g7.database.jooq.tables.pojos.ConversationReviews
import com.g7.database.jooq.tables.pojos.Conversations
import com.g7.database.jooq.tables.pojos.Messages
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.jooq.impl.DSL.noCondition
import org.jooq.impl.DSL.row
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

fun DSLContext.messagesIn(
    conversationId: UUID,
    limit: Int,
    beforeId: UUID? = null,
): List<Messages> {
    val cursor =
        beforeId?.let {
            selectFrom(MESSAGES)
                .where(MESSAGES.ID.eq(it))
                .and(MESSAGES.CONVERSATION_ID.eq(conversationId))
                .fetchOne() ?: return emptyList()
        }
    return selectFrom(MESSAGES)
        .where(MESSAGES.CONVERSATION_ID.eq(conversationId))
        .and(
            cursor?.let {
                row(MESSAGES.CREATED_AT, MESSAGES.ID).lt(it.createdAt, it.id)
            } ?: noCondition(),
        ).orderBy(MESSAGES.CREATED_AT.desc(), MESSAGES.ID.desc())
        .limit(limit)
        .fetchInto(Messages::class.java)
        .reversed()
}

fun DSLContext.unreadCount(
    conv: Conversations,
    userId: UUID,
): Int {
    var readAt = conv.sellerLastReadAt
    if (conv.buyerId == userId) {
        readAt = conv.buyerLastReadAt
    }

    var condition: Condition =
        MESSAGES.CONVERSATION_ID.eq(conv.id).and(MESSAGES.SENDER_ID.ne(userId))
    if (readAt != null) {
        condition = condition.and(MESSAGES.CREATED_AT.gt(readAt))
    }
    return fetchCount(MESSAGES, condition)
}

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

// listing must still be open for the conversation to accept new messages
fun DSLContext.requireOpenListing(conversationId: UUID) {
    val listingId =
        select(CONVERSATIONS.LISTING_ID)
            .from(CONVERSATIONS)
            .where(CONVERSATIONS.ID.eq(conversationId))
            .fetchSingle()
            .value1()
    val status =
        select(LISTINGS_CURRENT.STATUS)
            .from(LISTINGS_CURRENT)
            .where(LISTINGS_CURRENT.LISTING_ID.eq(listingId))
            .fetchSingle()
            .value1()
    require(status == ListingStatus.active) { "Listing is closed" }
}

// one review per person, once listing is done
fun DSLContext.submitReview(
    conversationId: UUID,
    reviewerId: UUID,
    thumbsUp: Boolean,
): ConversationReviews {
    val conv =
        conversationFor(conversationId, reviewerId)
            ?: error("Forbidden")
    val status =
        select(LISTINGS_CURRENT.STATUS)
            .from(LISTINGS_CURRENT)
            .where(LISTINGS_CURRENT.LISTING_ID.eq(conv.listingId))
            .fetchSingle()
            .value1()
    require(
        status == ListingStatus.sold,
    ) { "Listing is not finished" }
    return insertInto(CONVERSATION_REVIEWS)
        .set(CONVERSATION_REVIEWS.CONVERSATION_ID, conversationId)
        .set(CONVERSATION_REVIEWS.REVIEWER_ID, reviewerId)
        .set(CONVERSATION_REVIEWS.THUMBS_UP, thumbsUp)
        .onConflict(
            CONVERSATION_REVIEWS.CONVERSATION_ID,
            CONVERSATION_REVIEWS.REVIEWER_ID,
        ).doNothing()
        .returning()
        .fetchOneInto(ConversationReviews::class.java)
        ?: error("Already reviewed")
}

fun DSLContext.reviewFor(
    conversationId: UUID,
    reviewerId: UUID,
): ConversationReviews? =
    selectFrom(CONVERSATION_REVIEWS)
        .where(CONVERSATION_REVIEWS.CONVERSATION_ID.eq(conversationId))
        .and(CONVERSATION_REVIEWS.REVIEWER_ID.eq(reviewerId))
        .fetchOneInto(ConversationReviews::class.java)

fun DSLContext.requireOpenListingForListing(listingId: UUID) {
    val status =
        select(LISTINGS_CURRENT.STATUS)
            .from(LISTINGS_CURRENT)
            .where(LISTINGS_CURRENT.LISTING_ID.eq(listingId))
            .fetchSingle()
            .value1()
    require(status == ListingStatus.active) { "Listing is closed" }
}

private const val PERCENT = 100.0

data class Reputation(
    val userId: UUID,
    val up: Int,
    val down: Int,
) {
    val total: Int get() = up + down
    val percent: Int?
        get() =
            if (total ==
                0
            ) {
                null
            } else {
                Math.round(PERCENT * up / total).toInt()
            }
}

fun DSLContext.reputationFor(userId: UUID): Reputation {
    val up = DSL.count().filterWhere(CONVERSATION_REVIEWS.THUMBS_UP.isTrue)
    val down = DSL.count().filterWhere(CONVERSATION_REVIEWS.THUMBS_UP.isFalse)
    val row =
        select(up, down)
            .from(CONVERSATION_REVIEWS)
            .join(CONVERSATIONS)
            .on(CONVERSATION_REVIEWS.CONVERSATION_ID.eq(CONVERSATIONS.ID))
            .where(CONVERSATION_REVIEWS.REVIEWER_ID.ne(userId))
            .and(
                CONVERSATIONS.BUYER_ID
                    .eq(userId)
                    .or(CONVERSATIONS.SELLER_ID.eq(userId)),
            ).fetchSingle()
    return Reputation(userId, row.value1() ?: 0, row.value2() ?: 0)
}
