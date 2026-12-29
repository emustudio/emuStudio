/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.CompilerMessage;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Everything that a successful assembly produced, before anything is written.
 */
public final class AssemblyResult {
    final ProgramImage image;
    final List<SourceAnnotations.Entry> annotations;
    final List<CompilerMessage> warnings;
    final List<SaveRequest> saves;
    final Set<Path> inputFiles;

    public AssemblyResult(ProgramImage image, SourceAnnotations annotations, Collection<CompilerMessage> warnings,
                          List<SaveRequest> saves, Set<Path> inputFiles) {
        this.image = image;
        this.annotations = annotations.entries();
        this.warnings = List.copyOf(warnings);
        this.saves = List.copyOf(saves);
        this.inputFiles = Set.copyOf(inputFiles);
    }
}
