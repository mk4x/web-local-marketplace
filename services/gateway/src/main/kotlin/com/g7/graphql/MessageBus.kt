package com.g7.graphql

import com.g7.messaging.v1.Conversation
import com.g7.messaging.v1.Message
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class MessageBus {
    private val messageEvents =
        MutableSharedFlow<Pair<Conversation, Message>>(
            extraBufferCapacity = 100,
        )
    private val readEvents =
        MutableSharedFlow<Conversation>(extraBufferCapacity = 100)

    val messages = messageEvents.asSharedFlow()
    val reads = readEvents.asSharedFlow()

    fun publish(
        conversation: Conversation,
        message: Message,
    ) {
        messageEvents.tryEmit(conversation to message)
    }

    fun publishRead(conversation: Conversation) {
        readEvents.tryEmit(conversation)
    }
}
