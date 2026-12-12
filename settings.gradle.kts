pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "editsle"
include(":core", ":reader-desktop", ":ui", ":desktopApp", ":androidApp")
