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

rootProject.name = "kiln"
include(":core")
include(":app")
include(":terminal")
// The Play edition's on-phone models (decision #98): Play Asset Delivery packs, made from app/src/main/jniLibs.
include(":phonemodel")
include(":voicemodels")
