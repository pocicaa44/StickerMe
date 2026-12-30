pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "stickerme"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(
    "app"
)
