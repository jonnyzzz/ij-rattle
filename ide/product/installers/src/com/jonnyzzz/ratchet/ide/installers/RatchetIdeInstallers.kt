package com.jonnyzzz.ratchet.ide.installers

import org.jetbrains.intellij.build.BuildLifetime
import org.jetbrains.intellij.build.BuildOptions
import org.jetbrains.intellij.build.BuildPaths.Companion.COMMUNITY_ROOT
import org.jetbrains.intellij.build.impl.buildDistributions
import org.jetbrains.intellij.build.impl.createBuildContext

/** Builds the downloads. `ide/build.sh` starts it, and passes the options as system properties. */
object RatchetIdeInstallers {
  @JvmStatic
  fun main(args: Array<String>) {
    val home = COMMUNITY_ROOT.communityRoot
    val options = BuildOptions().apply {
      incrementalCompilation = true
      useCompiledClassesFromProjectOutput = false
      buildStepsToSkip += setOf(
        // There are no certificates. See ide/README.md
        BuildOptions.MAC_SIGN_STEP,
        BuildOptions.MAC_NOTARIZE_STEP,
        BuildOptions.WIN_SIGN_STEP,
        // Not released
        BuildOptions.CROSS_PLATFORM_DISTRIBUTION_STEP,
        BuildOptions.SOURCES_ARCHIVE_STEP,
        BuildOptions.MAVEN_ARTIFACTS_STEP,
        BuildOptions.NON_BUNDLED_PLUGINS_STEP,
        BuildOptions.ARCHIVE_PLUGINS,
      )
    }
    BuildLifetime().use { lifetime ->
      val context = createBuildContext(
        projectHome = home,
        productProperties = RatchetIdeProperties(home),
        options = options,
        lifetime = lifetime,
      )
      context.compileModules(moduleNames = null)
      buildDistributions(context)
    }
  }
}
