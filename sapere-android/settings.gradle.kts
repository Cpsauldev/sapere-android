pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        if (providers.gradleProperty("onyx").isPresent) {
            maven("https://jitpack.io")
            maven("http://repo.boox.com/repository/maven-public/") {
                isAllowInsecureProtocol = true
                content {
                    includeGroupByRegex("com\\.onyx.*")
                    // What those use and isn't in the usual places
                    includeGroup("pub.devrel")
                    includeGroup("com.jakewharton.hugo.fix")
                }
            }
        }
    }
}

rootProject.name = "sapere"
include(":app")
