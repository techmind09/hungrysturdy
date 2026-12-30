pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven { setUrl("https://jitpack.io") }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)

    repositories {
        google()
        mavenCentral()
        maven { setUrl("https://jitpack.io") }
    }
}

rootProject.name = "hungrysturdy"
include(":MovieFox")
include(":Big Boss")
include(":KDrama")
include(":Anime")
include(":CineGoHD")
include(":DramaVerse")
include(":PRMovies")
include(":KatDrama")
