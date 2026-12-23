pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "lullo-native"
include(":core")
// the Apple build on a Mac needs no Android SDK
if (!providers.gradleProperty("coreOnly").isPresent) include(":android")
