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
include(":Multi")
include(":Multi2")
include(":MovieFox")
include(":AllowTV")
include(":Live")
include(":Big Boss")
include(":KDrama")
