/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.spi;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.function.Predicate;

/** Optional plugin controls in emuStudio's Compiler output panel. The host calls UI methods on the EDT. */
public interface CompilerOutputContext extends Context {
    /** Returns the component placed in the header. The plugin controls its visibility. */
    JComponent getHeaderComponent();

    /** Returns the component placed below the header. The plugin controls its visibility. */
    JComponent getInlineComponent();

    /** Lets the plugin match its own compiler publication to the displayed build. */
    void showBuild(Path source, Predicate<CompiledProgram<?>> isDisplayedBuild);

    /** Dismisses controls for the previous build before another build starts or output is cleared. */
    void clearBuild();
}
