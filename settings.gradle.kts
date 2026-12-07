pluginManagement {
    repositories {
        google {
            content {
                maven { url = uri("https://maven.myket.ir") }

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
        maven { url = uri("https://maven.myket.ir") }
        google()
        mavenCentral()
    }
}

rootProject.name = "SecMessage"
include(":androidApp")
include(":composeApp")
