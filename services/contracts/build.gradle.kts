plugins {
    `java-library`
    kotlin("jvm")
    id("com.google.protobuf")
    id("org.jlleitschuh.gradle.ktlint")
    id("io.gitlab.arturbosch.detekt")
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    api("com.google.protobuf:protobuf-kotlin:4.37.0")
    api("io.grpc:grpc-kotlin-stub:1.5.0")
    api("io.grpc:grpc-protobuf:1.86.0")
    api("io.grpc:grpc-stub:1.86.0")
}

protobuf {
    protoc {
        val localProtoc = providers.environmentVariable("PROTOC")
        if (localProtoc.isPresent) {
            path = localProtoc.get()
        } else {
            artifact = "com.google.protobuf:protoc:4.37.0"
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
