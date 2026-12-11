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
        // GeckoView (Firefox engine) is published only on Mozilla's Maven.
        maven("https://maven.mozilla.org/maven2/") { content { includeGroup("org.mozilla.geckoview") } }
        // Purpose: consume the CI candidate's full Maven publication, scoped to its distinct module.
        // Invocation: isolated parity job passes -PparityMaven. Contract: never substitutes stock release dependencies.
        // Verification: parity CI dependency report and native hash receipt.
        // Exclusive routing also prevents snapshot metadata probes against public repositories.
        // Transitives retain their normal repositories; only this candidate module is local-only.
        providers.gradleProperty("parityMaven").orNull?.let { repo ->
            exclusiveContent {
                forRepository { maven(repo) }
                filter { includeModule("org.mozilla.geckoview", "geckoview-default-omni") }
            }
        }
    }
}

rootProject.name = "Safari26"
include(":app")
