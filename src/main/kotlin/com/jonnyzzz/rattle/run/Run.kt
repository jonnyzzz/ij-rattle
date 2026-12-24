// Adapted from the run configurations in https://github.com/ptmt/rattle-intellij-plugin
// Copyright (c) 2026 Dima Loktev, under the MIT License: see NOTICE.md
package com.jonnyzzz.rattle.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.Executor
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.ConfigurationTypeBase
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunConfigurationOptions
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.lineMarker.ExecutorAction
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.execution.process.ColoredProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.icons.AllIcons
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement
import com.intellij.ui.components.JBTextField
import com.intellij.util.execution.ParametersListUtil
import com.intellij.util.ui.FormBuilder
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.tools.Tools
import com.jonnyzzz.rattle.tools.ToolsSettings
import javax.swing.JComponent

class SourceRunConfigurationType : ConfigurationTypeBase("com.jonnyzzz.rattle.run", "Rattle and AnTT", "Runs a check, a test or a program", AllIcons.Actions.Execute) {
    init {
        addFactory(object : ConfigurationFactory(this) {
            override fun getId(): String = "com.jonnyzzz.rattle.run"
            override fun createTemplateConfiguration(project: Project): RunConfiguration = SourceRunConfiguration(project, this)
            override fun getOptionsClass(): Class<SourceRunOptions> = SourceRunOptions::class.java
        })
    }
}

class SourceRunOptions : RunConfigurationOptions() {
    var command by string("")
    var folder by string("")
}

/** A command as one would type it, and the folder to run it in. */
class SourceRunConfiguration(project: Project, factory: ConfigurationFactory) : RunConfigurationBase<SourceRunOptions>(project, factory, "Rattle and AnTT") {
    public override fun getOptions(): SourceRunOptions = super.getOptions() as SourceRunOptions

    var command: String
        get() = options.command.orEmpty()
        set(value) { options.command = value }

    var folder: String
        get() = options.folder.orEmpty()
        set(value) { options.folder = value }

    override fun checkConfiguration() {
        if (command.isBlank()) throw RuntimeConfigurationError("The command is empty")
    }

    fun start(): ProcessHandler {
        val words = ParametersListUtil.parse(command)
        if (words.isEmpty()) throw ExecutionException("The command is empty")
        // The command stays as it is typed, so that a shared configuration works for others too
        if (words[0] == "antt") words[0] = Tools.find("antt")?.path ?: throw ExecutionException("There is no antt in your PATH. You can download it in ${ToolsSettings.PLACE}.")
        val line = GeneralCommandLine(words).withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
        folder.ifBlank { project.basePath }?.let(line::withWorkDirectory)
        return ColoredProcessHandler(line).also { ProcessTerminatedListener.attach(it) }
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState = object : CommandLineState(environment) {
        override fun startProcess(): ProcessHandler = start()
    }

    override fun getConfigurationEditor(): SettingsEditor<SourceRunConfiguration> = object : SettingsEditor<SourceRunConfiguration>() {
        private val command = JBTextField()
        private val folder = JBTextField()

        override fun createEditor(): JComponent = FormBuilder.createFormBuilder().addLabeledComponent("Command:", command).addLabeledComponent("Folder:", folder).panel

        override fun resetEditorFrom(from: SourceRunConfiguration) {
            command.text = from.command
            folder.text = from.folder
        }

        override fun applyEditorTo(to: SourceRunConfiguration) {
            to.command = command.text.trim()
            to.folder = folder.text.trim()
        }
    }
}

class SourceRunProducer : LazyRunConfigurationProducer<SourceRunConfiguration>() {
    override fun getConfigurationFactory(): ConfigurationFactory =
        ConfigurationTypeUtil.findConfigurationType(SourceRunConfigurationType::class.java).configurationFactories.single()

    override fun setupConfigurationFromContext(configuration: SourceRunConfiguration, context: ConfigurationContext, sourceElement: Ref<PsiElement>): Boolean {
        val command = command(context) ?: return false
        configuration.name = command.title
        configuration.command = command.line
        configuration.folder = command.folder.path
        return true
    }

    override fun isConfigurationFromContext(configuration: SourceRunConfiguration, context: ConfigurationContext): Boolean =
        command(context)?.let { it.line == configuration.command && it.folder.path == configuration.folder } ?: false

    private fun command(context: ConfigurationContext): Command? = context.psiLocation?.takeIf { it.containingFile is SourceFile }?.let(Commands::at)
}

class SourceRunMarkers : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        if (element.firstChild != null) return null
        val command = Commands.at(element) ?: return null
        return Info(AllIcons.RunConfigurations.TestState.Run, ExecutorAction.getActions(0)) { command.line }
    }
}
