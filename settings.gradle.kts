// Modified by MakeForge (2026)
rootProject.name = "Clapi"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
    }
}

include(
    ":editor-core",
    ":editor-ui",
    ":core-model",
    ":core-network",
    ":core-storage",
    ":core-scripting",
    ":mock-server",
    ":mcp-server",
    ":qa-tests",
    ":ui-shared",
    ":ui-desktop",
    ":sample-server"
)
