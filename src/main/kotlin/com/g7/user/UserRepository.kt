package com.g7.user

import com.g7.database.jooq.Tables.CURRENT_USERS
import com.g7.database.jooq.Tables.USERS
import com.g7.database.jooq.Tables.USER_VERSIONS
import com.g7.db.arg
import com.g7.db.column
import com.g7.db.fetchRows
import com.g7.db.read
import com.g7.db.types.EmailAddress
import com.g7.db.writeRows
import org.jooq.DSLContext
import org.jooq.Record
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
)

fun DSLContext.createUsers(users: List<NewUser>) =
    writeRows(INSERT, users.map { it.toRow() })

fun DSLContext.editProfiles(edits: List<ProfileEdit>) =
    writeRows(EDIT, edits.map { it.toRow() })

fun DSLContext.findUsers(ids: List<UUID>): List<UserProfile> =
    fetchRows(SELECT, mapOf("ids" to ids)).map { it.toUserProfile() }

private const val INSERT = """
with r as (
    select * from jsonb_to_recordset(cast(? as jsonb)) as r(
        id uuid,
        email text,
        display_name text,
        phone text,
        locale text,
        lon float8,
        lat float8
    )
), u as (
    insert into users (id, current_version, current_email)
    select id, 1, email from r
)
insert into user_versions (
    user_id,
    version,
    email,
    display_name,
    phone,
    locale,
    home_location
)
select
    id,
    1,
    email,
    display_name,
    phone,
    locale,
    cast(st_setsrid(st_makepoint(lon, lat), 4326) as geography)
from r
"""

private const val EDIT = """
with r as (
    select * from jsonb_to_recordset(cast(? as jsonb)) as r(
        id uuid,
        version bigint,
        email text,
        display_name text,
        phone text,
        bio text,
        avatar_url text,
        remove_avatar boolean,
        locale text,
        lon float8,
        lat float8,
        clear_location boolean
    )
), cur as (
    select v.*
    from r
    join users u on
        u.id = r.id
        and u.current_version = r.version
    join user_versions v on
        v.user_id = u.id
        and v.version = u.current_version
    for update of u
), ins as (
    insert into user_versions (
        user_id,
        version,
        prev_version,
        created_by,
        email,
        display_name,
        phone,
        bio,
        avatar_url,
        locale,
        home_location,
        is_deleted
    )
    select
        cur.user_id,
        cur.version + 1,
        cur.version,
        cur.user_id,
        coalesce(r.email, cur.email),
        coalesce(r.display_name, cur.display_name),
        coalesce(r.phone, cur.phone),
        coalesce(r.bio, cur.bio),
        case when r.remove_avatar then null
            else coalesce(r.avatar_url, cur.avatar_url)
        end,
        coalesce(r.locale, cur.locale),
        case when r.clear_location then null
            when r.lon is null or r.lat is null then cur.home_location
            else cast(st_setsrid(st_makepoint(r.lon, r.lat), 4326) as geography)
        end,
        cur.is_deleted
    from cur
    join r on r.id = cur.user_id
    returning user_id, version, email, is_deleted
)
update users u
set
    current_version = ins.version,
    current_email = ins.email,
    current_is_deleted = ins.is_deleted
from ins
where u.id = ins.user_id
"""

private const val SELECT = """
with p as (
    select * from jsonb_to_record(cast(? as jsonb)) as p(ids uuid[])
)
select
    user_id,
    version,
    cast(email as text) as email,
    display_name,
    phone,
    bio,
    avatar_url,
    locale,
    st_x(cast(home_location as geometry)) as lon,
    st_y(cast(home_location as geometry)) as lat
from current_users
where user_id in (select unnest(ids) from p)
"""

private val EMAIL = column("email", String::class.java)
private val LON = column("lon", Double::class.javaObjectType)
private val LAT = column("lat", Double::class.javaObjectType)
private val AVATAR_PATH =
    Regex(
        "avatars/[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.(jpg|png)",
    )

private fun NewUser.toRow() =
    mapOf(
        USERS.ID.arg(id),
        EMAIL.arg(email.address),
        USER_VERSIONS.DISPLAY_NAME.arg(displayName),
        USER_VERSIONS.PHONE.arg(phone),
        USER_VERSIONS.LOCALE.arg(locale),
        "lon" to lon,
        "lat" to lat,
    )

private fun ProfileEdit.toRow() =
    mapOf(
        USERS.ID.arg(userId),
        USER_VERSIONS.VERSION.arg(expectedVersion),
        "email" to email,
        USER_VERSIONS.DISPLAY_NAME.arg(displayName),
        USER_VERSIONS.PHONE.arg(phone),
        USER_VERSIONS.BIO.arg(bio),
        "avatar_url" to avatarUrl,
        "remove_avatar" to removeAvatar,
        USER_VERSIONS.LOCALE.arg(locale),
        "lon" to lon,
        "lat" to lat,
        "clear_location" to clearLocation,
    ).also {
        require(avatarUrl == null || AVATAR_PATH.matches(avatarUrl)) {
            "Invalid avatar path: $avatarUrl"
        }
    }

private fun Record.toUserProfile() =
    UserProfile(
        id = read(CURRENT_USERS.USER_ID),
        version = read(CURRENT_USERS.VERSION),
        email = EmailAddress(read(EMAIL)),
        displayName = read(CURRENT_USERS.DISPLAY_NAME),
        phone = read(CURRENT_USERS.PHONE),
        bio = read(CURRENT_USERS.BIO),
        avatarUrl = read(CURRENT_USERS.AVATAR_URL),
        locale = read(CURRENT_USERS.LOCALE),
        lon = read(LON),
        lat = read(LAT),
    )
