pluginManagement {
    repositories {
        if (System.getProperty("os.name") != "Mac OS X" || providers.gradleProperty("useMyketMirror").orNull == "true") {
            maven { url = uri("https://maven.myket.ir") }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { mavenCentral() }
            filter {
                includeGroup("com.composables")
                includeGroup("dev.chrisbanes.haze")
                includeVersionByRegex("org\\.openjfx", ".*", "21\\.0\\.11")
            }
        }
        if (System.getProperty("os.name") != "Mac OS X" || providers.gradleProperty("useMyketMirror").orNull == "true") {
            maven { url = uri("https://maven.myket.ir") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "SecMessage"
include(":androidApp")
include(":composeApp")
