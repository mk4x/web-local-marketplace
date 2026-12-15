package com.g7.db.types

import com.fasterxml.jackson.annotation.JsonCreator

data class EmailAddress(
    val address: String,
) {
    companion object {
        @JvmStatic
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        fun fromString(address: String): EmailAddress = EmailAddress(address)
    }

    init {
        require(address.isNotEmpty()) {
            "Email address shouldn't be empty"
        }
        require(address.contains('@')) {
            "Email address should contain '@'"
        }
        require(address.contains('@')) {
            "Email address should contain '@'"
        }
    }

    fun asString(): String = address
}
