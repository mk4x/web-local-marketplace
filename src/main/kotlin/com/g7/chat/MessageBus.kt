package com.g7.chat

import com.g7.database.jooq.tables.pojos.Messages
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

class MessageBus {
    private val board = MutableSharedFlow<Messages>(extraBufferCapacity = 100)
    val messages: SharedFlow<Messages> = board

    fun publish(message: Messages) {
        board.tryEmit(message)
    }
}
