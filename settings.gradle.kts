rootProject.name = "ocx-sdk-java"

includeBuild("build-logic")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

include(":ocx-sdk", ":ocx-sdk-consumers", ":ocx-gradle-plugin", ":ocx-docs-examples")
