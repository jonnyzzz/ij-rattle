package com.jonnyzzz.rattle.tools

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.MessageDialogBuilder
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.dsl.builder.Panel
import java.io.IOException
import javax.swing.JButton
import javax.swing.JLabel

/** The part of Settings | Languages & Frameworks | Rattle and AnTT that downloads the tools. Nothing is downloaded before a click and a yes. */
internal object ToolsSettings {
    const val PLACE = "Settings | Languages & Frameworks | Rattle and AnTT"
    private const val SITE = "https://rattle-foundation.github.io/install/"

    fun addTo(panel: Panel) {
        panel.group("Tools, a preview") {
            row {
                comment(
                    "The icons in the gutter and Reformat Code run <code>antt</code> and <code>rattle_format</code>, from your <code>PATH</code> or from here. " +
                        "The downloads are made by the <a href='$SITE'>Rattle Foundation</a>, a project of volunteers, and not by Anthropic or by this plugin. " +
                        "They are an early preview that nobody has audited, so use them only on code that you trust.",
                )
            }
            for ((product, title) in Tools.PRODUCTS) row("$title:") {
                val state = label("").component
                val download = button("Download...") {}.component
                val remove = button("Remove") {}.component
                val show = { show(product, state, download, remove) }
                download.addActionListener { choose(product, title, show) }
                remove.addActionListener { attempt("$title can't be removed") { Tools.remove(product) }; show() }
                show()
            }
        }
    }

    private fun show(product: String, state: JLabel, download: JButton, remove: JButton) {
        val version = Tools.version(product)
        state.text = version ?: "Not downloaded"
        download.text = if (version == null) "Download..." else "Update..."
        remove.isVisible = version != null
    }

    private fun choose(product: String, title: String, show: () -> Unit) {
        var item: Package? = null
        val isDone = attempt("The list of releases can't be read") {
            item = ProgressManager.getInstance().run(object : Task.WithResult<Package?, IOException>(null, "Looking for $title", true) {
                override fun compute(indicator: ProgressIndicator): Package? = Tools.newest(product, indicator)
            })
        }
        if (!isDone) return
        val found = item ?: return Messages.showInfoMessage("There is no $title for this kind of computer yet.", title)
        if (found.version == Tools.version(product)) return Messages.showInfoMessage("${found.version} is the newest version.", title)
        if (!MessageDialogBuilder.yesNo("Download $title ${found.version}?", question(found)).yesText("Download").noText("Cancel").ask(null as Project?)) return

        val modality = ModalityState.current()
        ProgressManager.getInstance().run(object : Task.Backgroundable(null, "Downloading $title", true) {
            override fun run(indicator: ProgressIndicator) = Tools.install(found, indicator)
            override fun onThrowable(error: Throwable) = failed("$title isn't installed", error)
            override fun onFinished() = ApplicationManager.getApplication().invokeLater(show, modality)
        })
    }

    internal fun question(item: Package): String = buildString {
        append("From ${item.url}\n\n")
        append("Download: ${StringUtil.formatFileSize(item.bytes)}. On the disk: ${StringUtil.formatFileSize(item.unpackedBytes)}.")
        if (item.needs.isNotEmpty()) append("\nIt needs: ${item.needs.joinToString()}.")
        append("\n\nIt is an unaudited preview by the Rattle Foundation, a project of volunteers.")
    }

    private fun attempt(message: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (problem: IOException) {
        failed(message, problem)
        false
    }

    private fun failed(message: String, problem: Throwable) {
        logger<Tools>().info(message, problem)
        Messages.showErrorDialog(problem.message ?: problem.javaClass.simpleName, message)
    }
}
