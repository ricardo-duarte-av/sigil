pluginManagement {
    includeBuild("build-logic")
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
    }
}

rootProject.name = "sigil"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:designsystem")
include(":core:nostr")
include(":core:relay")
include(":core:database")
include(":core:data")
include(":core:ui")
include(":feature:onboarding")
include(":feature:feed")
include(":feature:profile")
include(":feature:thread")
include(":feature:compose")
include(":feature:relays")
include(":feature:messages")
include(":feature:notifications")
include(":feature:articles")
