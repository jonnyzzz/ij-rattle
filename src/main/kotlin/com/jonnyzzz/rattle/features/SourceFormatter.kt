// Adapted from RattleExternalFormattingService.kt in https://github.com/ptmt/rattle-intellij-plugin
// Copyright (c) 2026 Dima Loktev, under the MIT License: see NOTICE.md
package com.jonnyzzz.rattle.features

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.formatting.service.AsyncDocumentFormattingService
import com.intellij.formatting.service.AsyncFormattingRequest
import com.intellij.formatting.service.FormattingService
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.psi.SourceFile
import java.io.File
import java.io.IOException
import java.time.Duration

/** Reformat Code with `rattle_format` and `antt fmt`. Without them it leaves the file to others, such as a language server. */
class SourceFormatter : AsyncDocumentFormattingService() {
    override fun getFeatures(): Set<FormattingService.Feature> = emptySet()
    override fun getName(): String = "Rattle and AnTT"
    override fun getNotificationGroupId(): String = "Rattle and AnTT formatting"

    // Bazel may have to build the formatter first
    override fun getTimeout(): Duration = Duration.ofMinutes(10)

    override fun canFormat(file: PsiFile): Boolean =
        file is SourceFile && file.virtualFile?.let { command(file.project, it, file is RattleFile) } != null

    override fun createFormattingTask(request: AsyncFormattingRequest): FormattingTask? {
        val file = request.context.containingFile
        val source = request.context.virtualFile ?: return null
        val isRattle = file is RattleFile
        val command = command(request.context.project, source, isRattle) ?: return null
        return object : FormattingTask {
            @Volatile private var process: CapturingProcessHandler? = null
            @Volatile private var isCancelled = false

            override fun run() {
                // rattle_format writes into the file that it gets. antt finds the operators of the project by the path of the file, and only reads it
                val copy = if (isRattle) FileUtil.createTempFile("format", ".rt") else null
                try {
                    val target = copy ?: File(source.path)
                    copy?.writeText(request.documentText)
                    if (copy == null && target.readText().replace("\r\n", "\n") != request.documentText) return fail("${source.name} has changed. Try again.")

                    val running = CapturingProcessHandler(command.withParameters(target.path)).also { process = it }
                    if (isCancelled) running.destroyProcess()
                    val output = running.runProcess()
                    if (isCancelled) return
                    val text = (copy?.readText() ?: output.stdout).replace("\r\n", "\n")
                    when {
                        output.exitCode != 0 -> fail(output.stderr.ifBlank { output.stdout }.trim().replace(target.path, source.name).ifEmpty { "The formatter has failed: ${output.exitCode}" })
                        text.isBlank() && request.documentText.isNotBlank() -> fail("The formatter has returned nothing")
                        else -> request.onTextReady(text)
                    }
                } catch (problem: ExecutionException) {
                    fail(problem.message.orEmpty())
                } catch (problem: IOException) {
                    fail(problem.message.orEmpty())
                } finally {
                    copy?.delete()
                }
            }

            private fun fail(message: String) = request.onError("${source.name} isn't formatted", StringUtil.escapeXmlEntities(message).replace("\n", "<br>"))

            override fun cancel(): Boolean {
                isCancelled = true
                process?.destroyProcess()
                return true
            }
        }
    }

    companion object {
        /** Tests replace it. */
        internal var find: (String) -> File? = ::inPath

        internal fun inPath(name: String): File? = PathEnvironmentVariableUtil.findInPath(name)

        private fun command(project: Project, source: VirtualFile, isRattle: Boolean): GeneralCommandLine? {
            if (!source.isInLocalFileSystem || source.name.endsWith(".core.antt")) return null
            val folder = source.parent ?: return null
            if (!isRattle) return find("antt")?.let { line(it, folder, "fmt", "--stdout") }
            find("rattle_format")?.let { return line(it, folder) }
            // Bazel runs code from the project to build and run the formatter.
            if (!TrustedProjects.isProjectTrusted(project)) return null
            val root = generateSequence(folder) { it.parent }.firstOrNull { it.findChild("MODULE.bazel") != null } ?: return null
            if (root.findFileByRelativePath("tools/format/cli/BUILD.bazel") == null) return null
            return find("bazel")?.let { line(it, root, "run", "//tools/format/cli:rattle_format", "--") }
        }

        private fun line(tool: File, folder: VirtualFile, vararg parameters: String): GeneralCommandLine =
            GeneralCommandLine(tool.path, *parameters).withWorkDirectory(folder.path).withCharset(Charsets.UTF_8)
                .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
    }
}
