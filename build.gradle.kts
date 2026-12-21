import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform")
}

group = "com.jonnyzzz.rattle"
version = "0.1.0"

dependencies {
    intellijPlatform {
        // The platform build of the stable Android Studio (262.10968)
        intellijIdea("2026.2.3") {
            // The ZIP is the same for each OS, and needs no DMG to be mounted
            useInstaller = false
        }
        jetbrainsRuntime()
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(25)
}

// The IDE provides the Kotlin standard library
configurations.runtimeClasspath {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
}

tasks.test {
    // A checkout of Rattle, to test the lexers on: ./gradlew test -PrattleSources=../rattle
    providers.gradleProperty("rattleSources").orNull?.let { systemProperty("rattle.sources", file(it).absolutePath) }
}

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        id = "com.jonnyzzz.rattle-intellij"
        name = "Rattle"
        version = project.version.toString()

        ideaVersion {
            sinceBuild = "262"
            untilBuild = provider { null }
        }
    }

    pluginVerification {
        // One of these, or all of them: ./gradlew verifyPlugin -PverifyIde=AndroidStudio-2026.2.3.6
        val verifyIde = providers.gradleProperty("verifyIde").orNull
        ides {
            for ((type, version) in listOf(
                IntelliJPlatformType.IntellijIdea to "2026.2.3",
                IntelliJPlatformType.IntellijIdea to "2026.3.2",
                IntelliJPlatformType.AndroidStudio to "2026.2.3.6",
            )) {
                if (verifyIde == null || verifyIde == "$type-$version") create(type, version) {
                    // Android Studio has only installers
                    useInstaller = type == IntelliJPlatformType.AndroidStudio
                }
            }
        }
    }
}
