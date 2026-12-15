plugins {
    `java-library`
    `java-test-fixtures`
    kotlin("jvm")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
    id("org.jooq.jooq-codegen-gradle")
    id("org.flywaydb.flyway")
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":services:contracts"))
    api("org.jooq:jooq:3.21.10")
    api("com.zaxxer:HikariCP:7.1.0")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")
    api("org.flywaydb:flyway-core:13.14.0")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:13.14.0")
    api("org.postgresql:postgresql:42.7.15")
    jooqCodegen("org.postgresql:postgresql:42.7.15")
    testFixturesApi("org.testcontainers:testcontainers-postgresql:2.0.5")
    testFixturesImplementation(kotlin("test-junit5"))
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
