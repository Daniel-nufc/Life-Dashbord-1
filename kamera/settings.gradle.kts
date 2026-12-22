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

// Eigenständiges Projekt – hat mit dem Life Dashboard nichts zu tun.
rootProject.name = "Blickwinkel"
include(":app")
include(":composer")
