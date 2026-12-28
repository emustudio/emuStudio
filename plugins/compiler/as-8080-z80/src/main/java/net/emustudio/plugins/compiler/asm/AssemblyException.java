/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;

import java.util.Collection;
import java.util.List;

/**
 * All errors which one assembly pass found.
 */
public final class AssemblyException extends CompileException {
    final List<CompilerMessage> errors;

    /**
     * @param errors errors; at least one
     */
    public AssemblyException(Collection<CompilerMessage> errors) {
        this(List.copyOf(errors));
    }

    private AssemblyException(List<CompilerMessage> errors) {
        super(errors.get(0).getText(), errors.get(0).getPosition().orElse(null));
        this.errors = errors;
    }
}
