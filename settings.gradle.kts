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

rootProject.name = "NetMap"

include(
    ":app",
    ":core:model",
    ":core:data",
    ":core:ui",
    ":capture",
    ":geo",
    ":feature:map",
    ":feature:logs",
    ":feature:legend",
)
