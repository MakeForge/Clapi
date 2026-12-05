// Modified by MakeForge (2026)
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    jvm("desktop")

    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            implementation(project(":core-network"))
            implementation(project(":core-storage"))
            implementation(project(":core-scripting"))
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlin.logging)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.netty)
            implementation(libs.grpc.netty.shaded)
            implementation(libs.grpc.protobuf)
            implementation(libs.grpc.stub)
            implementation(libs.protobuf.java)
            implementation(libs.protobuf.java.util)
            implementation(libs.protoc.jar)
            implementation(libs.coroutines.guava)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
            implementation(libs.ktor.server.test.host)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.cio)
        }
    }
}
