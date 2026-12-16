package com.g7.db.types

import org.jooq.Converter

class CategoryPathConverter : Converter<String, CategoryPath> {
    override fun from(databaseObject: String?): CategoryPath? =
        databaseObject?.let(CategoryPath::parse)

    override fun to(userObject: CategoryPath?): String? = userObject?.toString()

    override fun fromType(): Class<String> = String::class.java

    override fun toType(): Class<CategoryPath> = CategoryPath::class.java
}

class EmailAddressConverter : Converter<String, EmailAddress> {
    override fun from(databaseObject: String?): EmailAddress? =
        databaseObject?.let(::EmailAddress)

    override fun to(userObject: EmailAddress?): String? = userObject?.address

    override fun fromType(): Class<String> = String::class.java

    override fun toType(): Class<EmailAddress> = EmailAddress::class.java
}
