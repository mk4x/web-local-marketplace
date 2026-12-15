plugins {
    application
    kotlin("jvm")
    id("com.google.protobuf")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

application {
    mainClass = "com.g7.accounts.AccountsServiceKt"
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":services:contracts"))
    implementation("io.grpc:grpc-netty-shaded:1.86.0")
    implementation("io.grpc:grpc-kotlin-stub:1.5.0")
    implementation("io.grpc:grpc-protobuf:1.86.0")
    implementation("io.grpc:grpc-stub:1.86.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("ch.qos.logback:logback-classic:1.6.8")
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.flywaydb:flyway-core:13.14.0")
    testImplementation("org.flywaydb:flyway-database-postgresql:13.14.0")
    testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
}

sourceSets {
    test {
        resources.srcDir(rootProject.file("src/main/resources"))
    }
}

tasks.test {
    useJUnitPlatform()
}

protobuf {
    protoc {
        val localProtoc = providers.environmentVariable("PROTOC")
        if (localProtoc.isPresent) {
            path = localProtoc.get()
        } else {
            artifact = "com.google.protobuf:protoc:4.36.2"
        }
    }
    plugins {
        create("grpc") {
            val localPlugin =
                providers.environmentVariable("PROTOC_GEN_GRPC_JAVA")
            if (localPlugin.isPresent) {
                path = localPlugin.get()
            } else {
                artifact = "io.grpc:protoc-gen-grpc-java:1.86.0"
            }
        }
        create("grpckt") {
            artifact = "io.grpc:protoc-gen-grpc-kotlin:1.5.0:jdk8@jar"
        }
    }
    generateProtoTasks {
        all().configureEach {
            plugins {
                create("grpc")
                create("grpckt")
            }
        }
    }
}

sourceSets {
    main {
        proto {
            srcDir(rootProject.file("proto"))
        }
    }
}
