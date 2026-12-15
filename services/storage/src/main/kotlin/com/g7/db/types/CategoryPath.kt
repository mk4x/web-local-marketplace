package com.g7.db.types

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue

data class CategoryPath(
    val segments: List<String>,
) {
    init {
        require(segments.isNotEmpty()) { "Category path shouldn't be empty" }
        require(segments.all { it.isNotEmpty() && it.matches(LABEL) }) {
            "Category path contains an invalid label"
        }
    }

    override fun toString(): String = segments.joinToString(".")

    @JsonValue
    fun asString(): String = toString()

    companion object {
        @JvmStatic
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        fun fromString(path: String): CategoryPath = parse(path)

        fun parse(path: String): CategoryPath = CategoryPath(path.split('.'))

        private val LABEL = Regex("[A-Za-z0-9_]+")
    }
}
