// Modified by MakeForge (2026)
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

val generatedBuildInfoDir = layout.buildDirectory.dir("generated/source/buildinfo/commonMain/kotlin")

val generateBuildInfo by tasks.registering {
    val outputDir = generatedBuildInfoDir
    val appVersion = rootProject.findProperty("appVersion")?.toString() ?: "dev"

    inputs.property("appVersion", appVersion)
    outputs.dir(outputDir)

    doLast {
        val outFile = outputDir.get().file("io/github/makeforge/clapi/core/model/ClapiVersion.kt").asFile
        outFile.parentFile.mkdirs()
        outFile.writeText(
            """
            package io.github.makeforge.clapi.core.model

            object ClapiVersion {
                const val APP_VERSION: String = "$appVersion"
            }
            """.trimIndent() + "\n",
        )
    }
}

kotlin {
    jvm("desktop")

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo)
            dependencies {
                implementation(libs.serialization.json)
                implementation(libs.coroutines.core)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
        }
    }
}
