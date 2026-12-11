pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven { url = uri("https://jitpack.io") } }
}
rootProject.name = "NEXUS AI"
include(":app")
include(":llama-android")
project(":llama-android").projectDir = file("third_party/llama.cpp/examples/llama.android/lib")
