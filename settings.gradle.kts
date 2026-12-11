pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "NEXUS AI"
include(":app")
include(":llama-android")
project(":llama-android").projectDir = file("third_party/llama.cpp/examples/llama.android/lib")
