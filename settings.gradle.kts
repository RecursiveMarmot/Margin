pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com[.]android.*|androidx[.].*|com[.]google[.]testing.*") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google { content { includeGroupByRegex("com[.]android.*|androidx[.].*|com[.]google[.]android.*|com[.]google[.]testing.*|com[.]google[.]mlkit.*|com[.]google[.]firebase.*") } }
        mavenCentral()
    }
}
rootProject.name = "Margin"
include(":app")
