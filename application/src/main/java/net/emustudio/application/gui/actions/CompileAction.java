/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.actions;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Saves the edited file and compiles it to a file next to it, with the first output type of the compiler. After a
 * successful compilation, the output offers loading the program with each loader which can take it.
 */
public class CompileAction extends AbstractAction {
    private final static Logger LOGGER = LoggerFactory.getLogger(CompileAction.class);

    private final VirtualComputer computer;
    private final ProgramLoaders programLoaders;
    private final ExtendedDialogs dialogs;
    private final Editor editor;
    private final CompilerOutputPanel compilerOutput;
    private final Runnable updateTitle;

    public CompileAction(VirtualComputer computer, ProgramLoaders programLoaders, ExtendedDialogs dialogs,
                         Editor editor, CompilerOutputPanel compilerOutput, Runnable updateTitle) {
        super("Compile",
                new ImageIcon(Objects.requireNonNull(
                        CompileAction.class.getResource("/net/emustudio/application/gui/dialogs/compile.png")
                ))
        );

        this.computer = Objects.requireNonNull(computer);
        this.programLoaders = Objects.requireNonNull(programLoaders);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.editor = Objects.requireNonNull(editor);
        this.compilerOutput = Objects.requireNonNull(compilerOutput);
        this.updateTitle = Objects.requireNonNull(updateTitle);

        putValue(SHORT_DESCRIPTION, "Save & Compile source file");
        putValue(MNEMONIC_KEY, KeyEvent.VK_C);

        setEnabled(computer.getCompiler().isPresent());
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        Optional<Compiler> compiler = computer.getCompiler();
        if (compiler.isEmpty()) {
            dialogs.showError("Compiler is not set", "Compile");
        } else if (editor.saveFile()) {
            updateTitle.run();
            editor.getCurrentFile().map(File::toPath).ifPresent(file -> compile(compiler.get(), file));
        }
    }

    private void compile(Compiler compiler, Path source) {
        compilerOutput.begin(source);

        List<FileType> outputTypes = compiler.getOutputFileTypes();
        if (outputTypes.isEmpty()) {
            compilerOutput.addError("The compiler has no output file type.");
            compilerOutput.finish(null, List.of());
            return;
        }
        Path output = FileType.replaceExtension(
                source, compiler.getSourceFileTypes(), outputTypes.get(0).getExtensions().get(0)
        );

        CompilerListener listener = new CompilerListener() {
            private boolean positionSet;

            @Override
            public void onMessage(CompilerMessage message) {
                int index = compilerOutput.add(message);
                if (!positionSet && message.getType() == CompilerMessage.Type.ERROR) {
                    message.getPosition()
                            .filter(position -> isSameFile(position.getFile(), source))
                            .ifPresent(position -> {
                                editor.setPosition(position.getLine(), position.getColumn());
                                compilerOutput.select(index);
                                positionSet = true;
                            });
                }
            }
        };

        boolean successful = false;
        compiler.addCompilerListener(listener);
        try {
            successful = compiler.compile(source, output);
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
        }
    }

    /**
     * @return true if both paths name the same file
     */
    public static boolean isSameFile(Path file, Path other) {
        return file.toAbsolutePath().normalize().equals(other.toAbsolutePath().normalize());
    }
}
