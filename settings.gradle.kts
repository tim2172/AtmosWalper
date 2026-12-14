pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "AtmosEngine"
include(":app", ":core", ":engine", ":renderer", ":particles", ":effects", ":physics",
    ":shaders", ":wallpaper", ":catalog", ":providers", ":storage", ":presets", ":sensors", ":settings")
