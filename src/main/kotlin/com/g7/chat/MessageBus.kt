package com.g7.chat

import com.g7.database.jooq.tables.pojos.Conversations
import com.g7.database.jooq.tables.pojos.Messages
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

class MessageBus {
    private val board = MutableSharedFlow<Messages>(extraBufferCapacity = 100)
    val messages: SharedFlow<Messages> = board

    // a conv where someone just read the messages
    private val readBoard =
        MutableSharedFlow<Conversations>(extraBufferCapacity = 100)
    val reads: SharedFlow<Conversations> = readBoard

    fun publish(message: Messages) {
        board.tryEmit(message)
    }

    fun publishRead(conv: Conversations) {
        readBoard.tryEmit(conv)
    }
}
