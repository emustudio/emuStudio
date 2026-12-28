/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

public class IfNodeTest extends AbstractCompilerTest {
    public IfNodeTest() {
        super(Dialect.Z80);
    }

    @Test
    public void testIfNodeIsProcessed() {
        compile(
                "if 1\n"
                        + "  rrca\n"
                        + "endif"
        );

        assertProgram(
                0x0F
        );
    }

    @Test
    public void testIfNodeIsNotProcessed() {
        compile(
                "if 0\n"
                        + "  rrca\n"
                        + "endif"
        );

        assertProgram();
    }

    @Test
    public void testIfNoteIsProcessedForNegativeExpression() {
        compile(
                "if -1\n"
                        + "  rrca\n"
                        + "endif"
        );

        assertProgram(
                0x0F
        );
    }

    @Test
    public void testIfCanEvaluateBackwardReferenceInExpression() {
        compile(
                "present equ 1\n"
                        + "if present\n"
                        + "  rrca\n"
                        + "endif\n"
        );

        assertProgram(
                0x0F
        );
    }
}
