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

rootProject.name = "Flox"

include(
    ":app",
    ":core:auth",
    ":core:data",
    ":core:player",
    ":core:ui",
    ":feature:auth",
    ":feature:home",
    ":feature:library",
    ":feature:media",
    ":feature:playback",
    ":feature:settings",
)
