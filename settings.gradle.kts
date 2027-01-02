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
include(":FilmSoo")
include(":Sflix")
include(":KMMovies")
include(":SkyMovies") 
include(":Mp4Moviez") 
include(":FilmyZila") 
include(":PRMovies") 
include(":TamilBlasters") 
