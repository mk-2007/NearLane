pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Instant"

include(
    ":app",
    ":core:model",
    ":core:crypto",
    ":core:protocol",
    ":core:transfer",
    ":connectivity",
    ":data",
    ":feature:pairing",
    ":feature:send",
    ":feature:receive"
)
