/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.CompileException;

import java.util.Collection;
import java.util.List;

/**
 * All errors which one assembly pass found.
 */
public final class AssemblyException extends CompileException {
    final List<Diagnostic> errors;

    /**
     * @param errors errors; at least one
     */
    public AssemblyException(Collection<Diagnostic> errors) {
        this(List.copyOf(errors));
    }

    private AssemblyException(List<Diagnostic> errors) {
        super(errors.get(0).text, errors.get(0).position);
        this.errors = errors;
    }
}
