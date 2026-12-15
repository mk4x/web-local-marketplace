package com.g7.user

import com.g7.db.types.EmailAddress
import java.util.UUID

data class NewUser(
    val email: EmailAddress,
    val displayName: String,
    val phone: String? = null,
    val locale: String = "da-dk",
    val lon: Double? = null,
    val lat: Double? = null,
    val id: UUID = UUID.randomUUID(),
)

data class ProfileEdit(
    val userId: UUID,
    val expectedVersion: Long,
    val displayName: String? = null,
    val phone: String? = null,
    val bio: String? = null,
    val avatarUrl: String? = null,
    val removeAvatar: Boolean = false,
    val email: String? = null,
    val password: String? = null,
    val locale: String? = null,
    val lon: Double? = null,
    val lat: Double? = null,
    val clearLocation: Boolean = false,
)

data class UserProfile(
    val id: UUID,
    val version: Long,
    val email: EmailAddress,
    val displayName: String,
    val phone: String?,
    val bio: String?,
    val avatarUrl: String?,
    val locale: String,
    val lon: Double?,
    val lat: Double?,
    val isGoogleUser: Boolean,
)
