pluginManagement {
    repositories {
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
        google()
        mavenCentral()
        // Community prebuilt TDLib (same artifact Paradox Uploader 1.7.3 uses). Only this group comes from JitPack.
        maven("https://jitpack.io") { content { includeGroup("com.github.fazilus") } }
    }
}

rootProject.name = "BondCam"

include(":app")
include(":core:common")
include(":core:model")
include(":core:database")
include(":core:datastore")
include(":core:security")
include(":core:designsystem")
include(":core:testing")
