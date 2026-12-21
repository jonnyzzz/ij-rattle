import org.jetbrains.intellij.platform.gradle.extensions.intellijPlatform

pluginManagement {
    repositories {
        maven("https://central.sonatype.com/repository/maven-snapshots/") {
            // Only the IntelliJ Platform Gradle Plugin comes from the snapshots
            content { includeGroupByRegex("org\\.jetbrains\\.intellij\\.platform.*") }
        }
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("org.jetbrains.intellij.platform.settings") version "2.20.2-SNAPSHOT"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        intellijPlatform {
            defaultRepositories()
            jetbrainsRuntime()
        }
    }
}

rootProject.name = "rattle-intellij"
