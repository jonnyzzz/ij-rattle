package com.jonnyzzz.ratchet.ide.installers

import com.intellij.platform.buildScripts.licenses.SoftwareBillOfMaterials.Options.DistributionLicense
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.intellij.build.ApplicationInfoProperties
import org.jetbrains.intellij.build.BuildContext
import org.jetbrains.intellij.build.FileAssociation
import org.jetbrains.intellij.build.JetBrainsRuntimeDistribution
import org.jetbrains.intellij.build.LinuxDistributionCustomizer
import org.jetbrains.intellij.build.MacDistributionCustomizer
import org.jetbrains.intellij.build.PRESIGNED_NATIVE_LIBS
import org.jetbrains.intellij.build.ProductProperties
import org.jetbrains.intellij.build.WindowsDistributionCustomizer
import org.jetbrains.intellij.build.linuxCustomizer
import org.jetbrains.intellij.build.macCustomizer
import org.jetbrains.intellij.build.productLayout.ProductModulesContentSpec
import org.jetbrains.intellij.build.windowsCustomizer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Ratchet IDE as a product of the IntelliJ Platform. The decisions behind it are in `ide/LEGAL.md`.
 *
 * It extends [ProductProperties] and not `JetBrainsProductProperties`, which is for JetBrains' own products.
 */
class RatchetIdeProperties(private val home: Path) : ProductProperties() {
  /** The folder `rattle` in the platform's sources, where `ide/build.sh` puts `ide/product` and the built plugins. */
  private val product = home.resolve("rattle")

  /** The same as our plugin's, such as 1.143. */
  private val version = checkNotNull(System.getProperty("rattle.version")) { "Set -Drattle.version, or use ide/build.sh" }

  init {
    platformPrefix = "Ratchet"
    applicationInfoModule = "ratchet.ide.customization"
    appInfoXmlReplacements = mapOf("RATTLE_VERSION" to version)
    imagesDirectoryPath = product.resolve("images")
    useSplash = true
    // Without Chromium, which is in intellij.jcef.plugin
    runtimeDistribution = JetBrainsRuntimeDistribution.VANILLA
    // Unpacks JNA and the like next to their JARs, where the launchers look for them
    presignedNativeLibs = PRESIGNED_NATIVE_LIBS

    productLayout.productImplementationModules = listOf("intellij.platform.starter")
    productLayout.bundledPluginModules = BUNDLED_PLUGINS
    productLayout.buildAllCompatiblePlugins = false
    productLayout.prepareCustomPluginRepositoryForPublishedPlugins = false
    // Plugins name modules that only JetBrains' closed sources have
    productLayout.skipUnresolvedContentModules = true
    productLayout.addPlatformSpec { layout ->
      // The IDE's file system, which the launchers put on Java's boot class path. JetBrainsProductProperties adds it in the same way
      layout.withModule("intellij.platform.core.nio.fs", "nio-fs.jar")
      // JetBrains' agreements, and the logos of its products
      layout.excludeFromModule("intellij.platform.resources",
                               listOf("eua*.html", "cwmGuestEua.html", "PrivacyPolicy*.html", "privacyEap.html", "consents*.json"))
      layout.excludeFromModule("intellij.platform.icons", listOf("idea_logo_welcome*.png", "ultimate/ideaUltimatePromo*.svg", "ultimate/pycharm*.svg",
                                                                   "modifiers/jetbrains*.svg", "welcome/learnTab/jetBrainsAcademy*.svg", "codeWithMe/cwmLogoToolbar*.svg"))
      layout.excludeFromModule("intellij.settingsSync.core", "icons/expui/jetBrains*.svg")
      layout.excludeFromModule("intellij.platform.ide.impl", "images/*Banner*.png")
    }

    baseDownloadUrl = "https://github.com/jonnyzzz/ij-rattle/releases/"
    sbomOptions.creator = "Person: Eugene Petrenko"
    sbomOptions.documentNamespace = "https://ratchet-ide.dev/spdx"
    sbomOptions.license = DistributionLicense(
      name = "Apache-2.0",
      text = Files.readString(product.resolve("legal/LICENSE.txt")),
      url = "https://www.apache.org/licenses/LICENSE-2.0",
      copyrightText = "Copyright 2026 Eugene Petrenko. Copyright 2000-2026 JetBrains s.r.o. and contributors",
    )
  }

  override val baseFileName: String
    get() = "ratchet-ide"

  /** The content is in `RatchetPlugin.xml`. */
  override fun getProductContentDescriptor(): ProductModulesContentSpec? = null

  override fun getBaseArtifactName(appInfo: ApplicationInfoProperties, buildNumber: String): String = "ratchet-ide-$version"

  override fun getOutputDirectoryName(appInfo: ApplicationInfoProperties): String = "ratchet-ide"

  /** The name of the folders for settings and caches. */
  override fun getSystemSelector(appInfo: ApplicationInfoProperties, buildNumber: String): String =
    "RatchetIDE${appInfo.majorVersion}.${appInfo.minorVersionMainPart}"

  /** Ours and Bazel's, which `ide/build.sh` has built before. */
  override fun getAdditionalPluginPaths(context: BuildContext): List<Path> =
    listOf("ij-rattle", "bazel-plugin").map { name ->
      product.resolve("plugins/$name").also { check(Files.isDirectory(it.resolve("lib"))) { "No plugin in $it" } }
    }

  /** Into `license`, where the platform puts the third-party licenses: macOS allows no files next to `Info.plist`. */
  override fun copyAdditionalFiles(targetDir: Path, context: BuildContext) {
    val licenses = Files.createDirectories(targetDir.resolve("license"))
    Files.list(product.resolve("legal")).use { files ->
      files.forEach { Files.copy(it, licenses.resolve(it.fileName), StandardCopyOption.REPLACE_EXISTING) }
    }
  }

  override fun createMacCustomizer(projectHome: Path): MacDistributionCustomizer = macCustomizer(projectHome) {
    bundleIdentifier = "dev.ratchet-ide"
    fileAssociations = FileAssociation.from("rt", "antt")
    rootDirectoryName { _, _ -> "Ratchet IDE.app" }
  }

  override fun createLinuxCustomizer(projectHome: Path): LinuxDistributionCustomizer = linuxCustomizer(projectHome) {
    rootDirectoryName { _, _ -> "ratchet-ide-$version" }
  }

  override fun createWindowsCustomizer(projectHome: Path): WindowsDistributionCustomizer = windowsCustomizer(projectHome) {
    fileAssociations = listOf("rt", "antt")
    associateIpr = false
    fullName { "Ratchet IDE" }
    installDirNameHandler { "Ratchet IDE" }
    uninstallFeedbackUrl { null }
  }
}

/**
 * All are from intellij-community. `ide/verify.py` has the same list by plugin IDs.
 *
 * Left out on purpose, see `ide/LEGAL.md`: TextMate (grammars under many licenses), GitHub and GitLab (they sign in through
 * JetBrains' services), Grazie and the MCP server (LGPL libraries and language models).
 */
private val BUNDLED_PLUGINS = persistentListOf(
  // What the platform itself is made of
  "intellij.java.aetherDependencyResolver.plugin",
  "intellij.grid.plugin",
  // The browser in the IDE: Chromium. Markdown's preview needs it
  "intellij.jcef.plugin",
  "intellij.jna.plugin",
  "intellij.pty4j.plugin",
  "intellij.platform.compose.plugin",
  "intellij.platform.bookmarks.plugin",
  "intellij.platform.navbar.plugin",
  "intellij.platform.problemView.plugin",
  "intellij.platform.testRunner.plugin",
  "intellij.platform.recentFiles.plugin",
  "intellij.platform.structuralSearch.plugin",
  "intellij.platform.structureView.plugin",
  "intellij.platform.tasks.plugin",
  "intellij.platform.execution.serviceView.plugin",
  "intellij.platform.todo.plugin",
  "intellij.platform.vcs.plugin",
  "intellij.platform.images",
  "intellij.xml.plugin",
  // Version control
  "intellij.vcs.git",
  "intellij.vcs.git.commit.modal",
  // Files that a Rattle project has
  "intellij.editorconfig.plugin",
  "intellij.json",
  "intellij.markdown",
  "intellij.properties",
  "intellij.sh.plugin",
  "intellij.toml",
  "intellij.yaml",
  "intellij.terminal",
  // Settings | Language Servers, to connect a server such as `antt lsp`. The LSP client itself is in the platform's core
  "intellij.lsp.ui.plugin",
)
