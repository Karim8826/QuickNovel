// https://developer.android.com/build#settings-file
pluginManagement {
    repositories {
        // Resolve Android Gradle Plugin directly from Google's Maven repository.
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
        mavenLocal()
        maven("https://jitpack.io")
    }
}

rootProject.name = "QuickNovel"
include(":app")
