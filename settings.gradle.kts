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

rootProject.name = "HassTiles"
include(":app")

// A made-up home that answers as Home Assistant does: the app's demo, and what the fake below serves.
include(":fake-home")

// A fake Home Assistant for trying the app on an emulator; see tools/fake-ha/README.md.
include(":fake-ha")
project(":fake-ha").projectDir = file("tools/fake-ha")
