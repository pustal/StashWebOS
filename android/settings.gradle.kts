// Android wrapper of Stash for webOS: the same web app (../dist) in a
// WebView, for Android TV, Google TV, Fire TV, phones and tablets.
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

rootProject.name = "Stash"
include(":app")
