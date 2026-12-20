rootProject.name = "Monad"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

// AGP 9 layout: `androidApp` is the Android application (entry points, manifest, resources,
// signing, Firebase). `composeApp` is the shared Kotlin Multiplatform library; it also builds the
// iOS framework the Xcode project links.
include(":androidApp")
include(":composeApp")
