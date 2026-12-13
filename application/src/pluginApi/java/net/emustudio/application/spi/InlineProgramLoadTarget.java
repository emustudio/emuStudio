/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.spi;

import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Desktop load target that collects user input in the Compiler output panel. */
public interface InlineProgramLoadTarget<C> extends CompiledProgramListener<C> {
    /** Returns the inline controls. The host calls this method on the EDT. */
    JComponent getInlineComponent();

    /** Binds the displayed build and lets the target report availability changes on the EDT. */
    void showBuild(Path source, CompiledProgram<C> program, Consumer<Boolean> availabilityChanged);

    /** Dismisses controls for the previous build. Called on the EDT. */
    void clearBuild();
}
