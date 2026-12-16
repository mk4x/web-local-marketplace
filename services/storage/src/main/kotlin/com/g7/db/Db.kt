package com.g7.db

import com.fasterxml.jackson.databind.json.JsonMapper
import com.g7.db.types.CategoryPath
import com.g7.db.types.EmailAddress
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.jooq.DSLContext
import org.jooq.EnumType
import org.jooq.Field
import org.jooq.Record
import org.jooq.Result
import org.jooq.SQLDialect
import org.jooq.impl.DSL

typealias Row = Map<String, Any?>

class StaleVersionException(
    message: String,
) : RuntimeException(message)

private val mapper = JsonMapper()

fun <T> Field<T>.arg(value: T?): Pair<String, Any?> =
    name to
        when (value) {
            is EnumType -> value.literal
            is CategoryPath -> value.toString()
            is EmailAddress -> value.address
            else -> value
        }

fun <T> column(
    name: String,
    type: Class<T>,
): Field<T> = DSL.field(DSL.name(name), type)

fun <T> Record.read(field: Field<T>): T = get(field)

fun DSLContext.fetchRows(
    sql: String,
    args: Row,
): Result<Record> = fetch(sql, mapper.writeValueAsString(args))

fun DSLContext.writeRows(
    sql: String,
    rows: List<Row>,
) {
    if (rows.isEmpty()) return
    transaction { tx -> tx.dsl().writeRowsInTransaction(sql, rows) }
}

fun DSLContext.writeRowsInTransaction(
    sql: String,
    rows: List<Row>,
) {
    if (rows.isEmpty()) return
    val written = execute(sql, mapper.writeValueAsString(rows))
    val missed = rows.size - written
    if (missed !=
        0
    ) {
        throw StaleVersionException("No row matched for $missed entries")
    }
}

class Database : AutoCloseable {
    val dataSource =
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = System.getenv("DB_URL")
                username = System.getenv("DB_USER")
                password = System.getenv("DB_PASSWORD")
            },
        )

    val dsl: DSLContext = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun close() {
        dataSource.close()
    }
}
