pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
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
