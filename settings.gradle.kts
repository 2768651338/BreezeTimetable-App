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
        maven("https://mvn.getui.com/nexus/content/repositories/releases/") {
            content {
                includeGroupByRegex("com\\.getui.*")
                includeGroup("com.zxid.sdk")
            }
        }
    }
}

rootProject.name = "YunshuTime"
include(":app")
