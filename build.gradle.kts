buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.flywaydb:flyway-database-postgresql:13.14.0")
    }
}

plugins {
    id("com.google.protobuf") version "0.10.1" apply false
    kotlin("jvm") version "2.5.0" apply false
    kotlin("plugin.serialization") version "2.5.0" apply false
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8" apply false
    id("io.ktor.plugin") version "3.6.2" apply false
    id("org.jooq.jooq-codegen-gradle") version "3.21.10" apply false
    id("org.flywaydb.flyway") version "13.14.0" apply false
}
