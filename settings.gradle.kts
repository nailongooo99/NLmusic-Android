pluginManagement {
    repositories {
        // Google serves AGP; Kotlin's official artifacts are in Maven Central.
        // Avoid unnecessary Google lookups for the Kotlin plugin and its marker.
        google {
            content {
                excludeGroup("org.jetbrains.kotlin")
                excludeGroup("org.jetbrains.kotlin.plugin.compose")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            // Compose's marker is only a POM pointing to this same implementation.
            // Keep the requested version; unversioned subproject requests stay unchanged.
            val version = requested.version
            if (requested.id.id == "org.jetbrains.kotlin.plugin.compose" && version != null) {
                useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$version")
            }
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.HChenX") }
        }
    }
}
rootProject.name = "NailongMusic"
include(":glasmio-core", ":glasmio-glass", ":glasmio-ui", ":glasmio-scaffold", ":glasmio-preference", ":glasmio-icons")

include(":coui-kit", ":app")
