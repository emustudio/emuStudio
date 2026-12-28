/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.Objects;

/**
 * An error or a warning found in the source code.
 */
public final class Diagnostic {
    final String text;
    final SourceCodePosition position;

    public Diagnostic(String text, SourceCodePosition position) {
        this.text = Objects.requireNonNull(text);
        this.position = position;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Diagnostic && text.equals(((Diagnostic) o).text)
                && Objects.equals(position, ((Diagnostic) o).position);
    }

    @Override
    public int hashCode() {
        return Objects.hash(text, position);
    }
}
