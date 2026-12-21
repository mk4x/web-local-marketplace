plugins {
    application
    kotlin("jvm")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

application {
    mainClass = "com.g7.recommendations.RecommendationsServiceKt"
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":services:contracts"))
    implementation(project(":services:storage"))
    testImplementation(testFixtures(project(":services:storage")))
    implementation("io.grpc:grpc-netty-shaded:1.86.0")
    implementation("io.grpc:grpc-kotlin-stub:1.5.0")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("ch.qos.logback:logback-classic:1.6.10")
    testImplementation(kotlin("test-junit5"))
    testImplementation(project(":services:accounts"))
    testImplementation(project(":services:catalog"))
    testImplementation("org.flywaydb:flyway-core:13.15.0")
    testImplementation("org.flywaydb:flyway-database-postgresql:13.15.0")
    testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
}

tasks.test {
    useJUnitPlatform()
}
