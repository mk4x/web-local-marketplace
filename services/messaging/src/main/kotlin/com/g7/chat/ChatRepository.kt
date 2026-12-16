@file:Suppress("TooManyFunctions")

package com.g7.chat

import com.g7.database.jooq.Tables.CONVERSATION_REVIEWS
import com.g7.database.jooq.Tables.LISTINGS
import com.g7.database.jooq.Tables.MESSAGES
import com.g7.database.jooq.tables.Conversations.CONVERSATIONS
import com.g7.database.jooq.tables.pojos.ConversationReviews
import com.g7.database.jooq.tables.pojos.Messages
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.jooq.impl.DSL.row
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

internal fun DSLContext.insertReview(
    conversationId: UUID,
    reviewerId: UUID,
    thumbsUp: Boolean,
): ConversationReviews? =
    insertInto(CONVERSATION_REVIEWS)
        .set(CONVERSATION_REVIEWS.CONVERSATION_ID, conversationId)
        .set(CONVERSATION_REVIEWS.REVIEWER_ID, reviewerId)
        .set(CONVERSATION_REVIEWS.THUMBS_UP, thumbsUp)
        .onConflict(
            CONVERSATION_REVIEWS.CONVERSATION_ID,
            CONVERSATION_REVIEWS.REVIEWER_ID,
        ).doNothing()
        .returning()
        .fetchOneInto(ConversationReviews::class.java)

fun DSLContext.reviewFor(
    conversationId: UUID,
    reviewerId: UUID,
): ConversationReviews? =
    selectFrom(CONVERSATION_REVIEWS)
        .where(CONVERSATION_REVIEWS.CONVERSATION_ID.eq(conversationId))
        .and(CONVERSATION_REVIEWS.REVIEWER_ID.eq(reviewerId))
        .fetchOneInto(ConversationReviews::class.java)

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
