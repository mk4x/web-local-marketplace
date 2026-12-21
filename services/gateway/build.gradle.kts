plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("io.ktor.plugin")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

application {
    mainClass = "com.g7.ApplicationKt"
}

kotlin { jvmToolchain(21) }

repositories { mavenCentral() }

dependencies {
    implementation(project(":services:contracts"))
    implementation(project(":services:storage"))
    implementation("io.grpc:grpc-netty-shaded:1.86.0")
    implementation("io.ktor:ktor-server-netty")
    implementation("io.ktor:ktor-server-websockets")
    implementation("io.ktor:ktor-server-auth")
    implementation("io.ktor:ktor-server-sessions")
    implementation("io.ktor:ktor-server-content-negotiation")
    implementation("io.ktor:ktor-client-cio")
    implementation("io.ktor:ktor-client-content-negotiation")
    implementation("io.ktor:ktor-serialization-jackson")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactive:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("ch.qos.logback:logback-classic:1.6.10")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1")
    implementation("com.graphql-java:graphql-java:26.2")

    testImplementation(testFixtures(project(":services:storage")))
    testImplementation(project(":services:accounts"))
    testImplementation(project(":services:catalog"))
    testImplementation(project(":services:messaging"))
    testImplementation(project(":services:recommendations"))
    testImplementation("io.ktor:ktor-server-test-host")
    testImplementation(kotlin("test-junit5"))
    testImplementation("io.grpc:grpc-inprocess:1.86.0")
}

tasks.test { useJUnitPlatform() }
