// https://developer.android.com/build#settings-file
pluginManagement {
    resolutionStrategy {
        eachPlugin {
            // Resolve the Android Gradle Plugin from Google's Maven artifact directly.
            // This avoids transient plugin-marker lookup failures in hosted CI.
            if (requested.id.id == "com.android.application") {
                useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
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
