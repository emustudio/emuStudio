/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.application.virtualcomputer.ProgramLoadTarget;
import net.emustudio.application.spi.InlineProgramLoadTarget;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.application.ui.Dialogs;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;


public class CompileAction extends AbstractAction {
    private final VirtualComputer computer;
    private final Dialogs dialogs;
    private final Editor editor;
    private final CompilerOutputPanel compilerOutput;
    private final Runnable updateTitle;
    private FileType outputFileType;
    private Runnable programLoaded = () -> {};

    public CompileAction(VirtualComputer computer, Dialogs dialogs, Editor editor,
                         CompilerOutputPanel compilerOutput, Runnable updateTitle) {
        super("Compile", loadIcon("/net/emustudio/application/gui/icons/compiler.png"));

        this.computer = Objects.requireNonNull(computer);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.editor = Objects.requireNonNull(editor);
        this.compilerOutput = Objects.requireNonNull(compilerOutput);
        this.updateTitle = Objects.requireNonNull(updateTitle);

        putValue(SHORT_DESCRIPTION, "Save & Compile source file");
        putValue(MNEMONIC_KEY, KeyEvent.VK_C);

        setEnabled(computer.getCompiler().isPresent());
    }

    public void setProgramLoaded(Runnable listener) {
        programLoaded = Objects.requireNonNull(listener);
    }

    public void setOutputFileType(FileType outputFileType) {
        this.outputFileType = outputFileType;
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        computer.getCompiler().ifPresentOrElse(compiler -> {
            if (!editor.saveFile()) return;
            updateTitle.run();
            editor.getCurrentFile().ifPresent(file -> compile(compiler, file.toPath()));
        }, () -> {
            dialogs.showError("Compiler is not set", "Compile");
        });
    }

    private void compile(Compiler compiler, Path source) {
        Optional<Path> output = Optional.ofNullable(outputFileType).map(type -> compiler.outputPath(source, type));
        compilerOutput.begin(source);
        setEnabled(false);
        computer.compileAsync(() -> {
            CompilerListener listener = message -> runOnEdt(() -> compilerOutput.append(message));
            compiler.addCompilerListener(listener);
            try {
                compiler.compile(source, output);
            } finally {
                compiler.removeCompilerListener(listener);
            }
        }).whenComplete((compiled, failure) -> SwingUtilities.invokeLater(() -> {
            if (failure != null) compilerOutput.appendFailure(messageOf(failure));
            Optional<VirtualComputer.PublishedProgram> publication = failure == null ? compiled : Optional.empty();
            Optional<CompiledProgram<?>> program = publication.flatMap(VirtualComputer.PublishedProgram::getProgram);
            compilerOutput.finish(failure == null, program,
                    publication.map(VirtualComputer.PublishedProgram::getTargets).orElseGet(List::of), this::load);
            setEnabled(true);
        }));
    }

    private void load(ProgramLoadTarget<?> target) {
        if (target.listener instanceof InlineProgramLoadTarget<?>) {
            try {
                target.load();
            } catch (RuntimeException failure) {
                compilerOutput.loadFinished(target, false, messageOf(failure));
            }
            return;
        }
        compilerOutput.loading(target);
        computer.loadProgram(target, null).whenComplete((outcome, failure) -> runOnEdt(() -> {
            boolean sourceUnavailable = outcome == EmulationController.LoadOutcome.SOURCE_STEPPING_UNAVAILABLE;
            compilerOutput.loadFinished(target, sourceUnavailable, failure == null ? null : messageOf(failure));
            if (failure == null && target.preparesExecution()) programLoaded.run();
        }));
    }

    private static String messageOf(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        return Objects.toString(cause.getMessage(), cause.getClass().getSimpleName());
    }

    private static void runOnEdt(Runnable operation) {
        if (SwingUtilities.isEventDispatchThread()) operation.run();
        else SwingUtilities.invokeLater(operation);
    }
}
