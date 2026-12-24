import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform")
}

group = "com.jonnyzzz.rattle"
// The release workflow sets it: ./gradlew buildPlugin -PpluginVersion=1.141
version = providers.gradleProperty("pluginVersion").getOrElse("1.0-dev")

dependencies {
    intellijPlatform {
        // The platform build of the stable Android Studio (262.10968)
        intellijIdea("2026.2.3") {
            // The ZIP is the same for each OS, and needs no DMG to be mounted
            useInstaller = false
        }
        jetbrainsRuntime()
        testFramework(TestFrameworkType.Platform)
        // Without a version, each build asks Maven Central for the newest one, and fails when that refuses GitHub's runners
        pluginVerifier("1.411")
    }
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(21)
}

// The IDE provides the Kotlin standard library
configurations.runtimeClasspath {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
}

tasks.test {
    // A checkout of Rattle, to test the lexers on: ./gradlew test -PrattleSources=../rattle
    providers.gradleProperty("rattleSources").orNull?.let { systemProperty("rattle.sources", file(it).absolutePath) }
    // The theorems of the gift cards, in a checkout of https://github.com/jonnyzzz/ratchet-ide: -PgiftProofs=../ratchet-ide/website/proofs. GiftsTest reads them, and writes their colors with -PupdateGifts
    providers.gradleProperty("giftProofs").orNull?.let {
        inputs.dir(it).withPropertyName("giftProofs").withPathSensitivity(PathSensitivity.RELATIVE)
        systemProperty("gift.proofs", file(it).absolutePath)
    }
    // The Rattle Foundation's archives and releases.json, to test the unpacking on: ./gradlew test --tests '*ToolsTest' -PrattlePackages=...
    providers.gradleProperty("rattlePackages").orNull?.let { systemProperty("rattle.packages", file(it).absolutePath) }
    providers.gradleProperty("updateGifts").orNull?.let { systemProperty("update.gifts", "true") }
}

// Into the plugin's folder, and so into its ZIP
tasks.prepareSandbox {
    from(listOf("EULA.md", "LICENSE.md", "NOTICE.md")) { into(pluginName) }
}

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        id = "com.jonnyzzz.rattle"
        name = "Rattle and AnTT"
        version = project.version.toString()

        ideaVersion {
            sinceBuild = "262"
            untilBuild = provider { null }
        }
    }

    pluginVerification {
        // All of these, or one: ./gradlew verifyPlugin -PverifyIde=AndroidStudio-2026.2.3.6
        val verifiedIdes = mapOf(
            "IntellijIdea-2026.2.3" to (IntelliJPlatformType.IntellijIdea to "2026.2.3"),
            "IntellijIdea-2026.3.2" to (IntelliJPlatformType.IntellijIdea to "2026.3.2"),
            "AndroidStudio-2026.2.3.6" to (IntelliJPlatformType.AndroidStudio to "2026.2.3.6"),
        )
        val verifyIde = providers.gradleProperty("verifyIde").orNull
        require(verifyIde == null || verifyIde in verifiedIdes) { "verifyIde is none of ${verifiedIdes.keys}" }
        ides {
            for ((name, ide) in verifiedIdes) {
                if (verifyIde == null || verifyIde == name) create(ide.first, ide.second) {
                    // Android Studio has only installers
                    useInstaller = ide.first == IntelliJPlatformType.AndroidStudio
                }
            }
        }
    }
}
