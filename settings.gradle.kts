pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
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
            }
        }
        mavenCentral()
    }
}

rootProject.name = "ynfo"

include(":domain")
include(":device-api")
include(":device-jvm")
include(":device-desktop")
include(":device-android")
include(":device-ios")
include(":app")
include(":desktopApp")
include(":androidApp")
