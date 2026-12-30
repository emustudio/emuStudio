/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Saves changed files and compiles the main file of the open project, or the edited file if no project is open. The
 * output is a file next to the source, with the selected output type of the compiler.
 * <p>
 * After a successful compilation, the output offers loading the program with each loader which can take it. After a
 * failed one, the editor shows the first error.
 */
final class CompileAction extends AbstractAction {
    private final static Logger LOGGER = LoggerFactory.getLogger(CompileAction.class);

    private final VirtualComputer computer;
    private final ProgramLoaders programLoaders;
    private final Dialogs dialogs;
    private final TabbedEditor editor;
    private final CompilerOutputPanel compilerOutput;
    private final ProjectActions projects;
    private final Consumer<SourceCodePosition> showSource;
    private FileType outputFileType; // null if the compiler has none

    /**
     * @param showSource opens a file and moves the cursor to the position
     */
    CompileAction(VirtualComputer computer, ProgramLoaders programLoaders, Dialogs dialogs, TabbedEditor editor,
                  CompilerOutputPanel compilerOutput, ProjectActions projects, Consumer<SourceCodePosition> showSource) {
        super("Compile", SwingIcons.load(GuiUtils.icon("compiler.svg")));

        this.computer = Objects.requireNonNull(computer);
        this.programLoaders = Objects.requireNonNull(programLoaders);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.editor = Objects.requireNonNull(editor);
        this.compilerOutput = Objects.requireNonNull(compilerOutput);
        this.projects = Objects.requireNonNull(projects);
        this.showSource = Objects.requireNonNull(showSource);
        this.outputFileType = computer.getCompiler()
                .flatMap(compiler -> compiler.getOutputFileTypes().stream().findFirst())
                .orElse(null);

        putValue(MNEMONIC_KEY, KeyEvent.VK_C);
        updateDescription();
        projects.addChangeListener(this::updateDescription);

        setEnabled(computer.getCompiler().isPresent());
    }

    private void updateDescription() {
        putValue(SHORT_DESCRIPTION, projects.getProject().map(project -> project.getMain()
                .map(main -> "Save & Compile " + project.getFolder().relativize(main).toString().replace('\\', '/'))
                .orElse("Save & Compile the main file (not set yet)")
        ).orElse("Save & Compile source file"));
    }

    /**
     * @param type type of files which the next compilation makes; the compiler must support it
     */
    void setOutputFileType(FileType type) {
        outputFileType = Objects.requireNonNull(type);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        Optional<Compiler> compiler = computer.getCompiler();
        if (compiler.isEmpty()) {
            dialogs.showError("Compiler is not set", "Compile");
        } else if (projects.getProject().isPresent()) {
            if (editor.saveChangedFiles()) {
                projects.mainFile().ifPresent(main -> compile(compiler.get(), main));
            }
        } else if (editor.saveAll()) {
            editor.getCurrentFile().map(File::toPath).ifPresent(file -> compile(compiler.get(), file));
        }
    }

    private void compile(Compiler compiler, Path source) {
        compilerOutput.begin(source);

        if (outputFileType == null) {
            compilerOutput.addError("The compiler has no output file type.");
            compilerOutput.finish(null, List.of());
            return;
        }
        Path output = FileType.replaceExtension(
                source, compiler.getSourceFileTypes(), outputFileType.getExtensions().get(0)
        );

        List<SourceCodePosition> firstError = new ArrayList<>(1);
        CompilerListener listener = new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                int index = compilerOutput.add(message);
                if (firstError.isEmpty() && message.getType() == CompilerMessage.Type.ERROR) {
                    message.getPosition().ifPresent(position -> {
                        compilerOutput.select(index);
                        firstError.add(position);
                    });
                }
            }
        };

        boolean successful = false;
        compiler.addCompilerListener(listener);
        try {
            successful = compiler.compile(source, output, projects.searchFolders());
        } catch (RuntimeException e) {
            LOGGER.error("Compiler failed on file {}", source, e);
            compilerOutput.addError("The compiler failed: " + e);
        } finally {
            compiler.removeCompilerListener(listener);
        }

        if (successful) {
            compilerOutput.finish(output, programLoaders.getTargets());
        } else {
            compilerOutput.finish(null, List.of());
            firstError.forEach(showSource);
        }
    }

    /**
     * @return true if both paths name the same file
     */
    static boolean isSameFile(Path file, Path other) {
        return file.toAbsolutePath().normalize().equals(other.toAbsolutePath().normalize());
    }
}
