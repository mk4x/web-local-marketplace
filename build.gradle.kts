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
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("io.ktor.plugin") version "3.6.2"
    id("org.jooq.jooq-codegen-gradle") version "3.21.10"
    id("org.flywaydb.flyway") version "13.14.0"
}

application {
    mainClass = "com.g7.ApplicationKt"
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":services:contracts"))
    implementation(project(":services:images"))
    implementation("io.grpc:grpc-netty-shaded:1.86.0")
    implementation("io.grpc:grpc-kotlin-stub:1.5.0")
    implementation("io.ktor:ktor-server-core")
    implementation("io.ktor:ktor-server-netty")
    implementation("io.ktor:ktor-server-websockets")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactive:1.11.0")
    implementation("io.ktor:ktor-server-content-negotiation")
    implementation("io.ktor:ktor-serialization-jackson")
    implementation("ch.qos.logback:logback-classic:1.6.8")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1")
    implementation("com.graphql-java:graphql-java:26.2")
    implementation("io.ktor:ktor-server-auth")
    implementation("io.ktor:ktor-server-sessions")
    implementation("io.ktor:ktor-client-cio")
    implementation("io.ktor:ktor-client-content-negotiation")
    implementation("io.ktor:ktor-serialization-jackson")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("ch.qos.logback:logback-classic:1.6.8")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1")
    implementation("com.graphql-java:graphql-java:26.2")

    // Database and migrations
    implementation("org.flywaydb:flyway-core:13.14.0")
    implementation("org.flywaydb:flyway-database-postgresql:13.14.0")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("org.jooq:jooq:3.21.10")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("com.zaxxer:HikariCP:7.1.0")
    runtimeOnly("org.postgresql:postgresql")

    jooqCodegen("org.postgresql:postgresql:42.7.15")

    testImplementation("io.ktor:ktor-server-test-host")
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
    testImplementation(project(":services:catalog"))
    testImplementation(project(":services:recommendations"))
    testImplementation("io.grpc:grpc-inprocess:1.86.0")
}

val generatedJooqDir = layout.projectDirectory.dir("src/main/generated")

val dbUrl =
    providers
        .environmentVariable("DB_URL")
        .orElse("jdbc:postgresql://localhost:5432/app")
val dbUser =
    providers
        .environmentVariable("DB_USER")
        .orElse("app")
val dbPassword =
    providers
        .environmentVariable("DB_PASSWORD")
        .orElse("app")

sourceSets {
    main {
        java.srcDir(generatedJooqDir)
    }
}

jooq {
    configuration {
        jdbc {
            driver = "org.postgresql.Driver"
            url = dbUrl.get()
            user = dbUser.get()
            password = dbPassword.get()
        }

        generator {
            name = "org.jooq.codegen.JavaGenerator"

            database {
                name = "org.jooq.meta.postgres.PostgresDatabase"
                inputSchema = "public"
                isIncludeDomains = false
                isIncludeRoutines = false
                excludes = "regexp_matches|regexp_split_to_table"

                forcedTypes {
                    forcedType {
                        name = "VARCHAR"
                        userType = "com.g7.db.types.CategoryPath"
                        converter = "com.g7.db.types.CategoryPathConverter"
                        includeExpression =
                            ".*(categories\\.(path|parent)|current_listings\\.category|listings_current\\.category|listing_versions\\.category|listing_interactions\\.search_category)"
                        includeTypes = "(?i:.*)"
                    }
                    forcedType {
                        name = "VARCHAR"
                        userType = "com.g7.db.types.EmailAddress"
                        converter = "com.g7.db.types.EmailAddressConverter"
                        includeExpression =
                            ".*(current_users\\.email|user_versions\\.email|users\\.current_email)"
                        includeTypes = "(?i:.*)"
                    }
                    forcedType {
                        name = "VARCHAR"
                        includeTypes = "(?i:(http_url|postal_address))"
                    }
                    forcedType {
                        name = "OTHER"
                        includeTypes =
                            "(?i:(amount_range|budget|geography|geometry|http_url|inet|postal_address|price|tag_list|tsmultirange|tstzmultirange|tstzrange|tsvector|url_list))"
                    }
                }
            }

            generate {
                isPojos = true
                isDaos = false
                isRecords = true
                isImmutablePojos = true
                isImplicitJoinPathsToOne = false
                isImplicitJoinPathsToMany = false
                isImplicitJoinPathsManyToMany = false
            }

            target {
                packageName = "com.g7.database.jooq"
                directory = generatedJooqDir.asFile.absolutePath
            }
        }
    }
}

flyway {
    url = System.getenv("DB_URL") ?: "jdbc:postgresql://localhost:5432/app"
    user = System.getenv("DB_USER") ?: "app"
    password = System.getenv("DB_PASSWORD") ?: "app"
}

tasks.named("jooqCodegen") {
    dependsOn("flywayMigrate")
}

ktlint {
    filter {
        exclude("**/generated/**")
        exclude("**/demo/**")
    }
}

detekt {
    buildUponDefaultConfig = true
    parallel = true
}

tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    exclude("**/demo/**")
}

tasks.test {
    useJUnitPlatform()
}
