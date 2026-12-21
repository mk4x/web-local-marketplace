plugins {
    application
    kotlin("jvm")
}

application {
    mainClass = "com.g7.demo.DatabaseInitKt"
}

kotlin { jvmToolchain(21) }

repositories { mavenCentral() }

dependencies {
    implementation(project(":services:storage"))
    implementation(project(":services:accounts"))
    implementation(project(":services:catalog"))
    implementation(project(":services:messaging"))
    implementation(project(":services:recommendations"))
    implementation(project(":services:images"))
    implementation("io.ktor:ktor-client-cio:3.6.3")
    implementation("ch.qos.logback:logback-classic:1.6.10")
}
