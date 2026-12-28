/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import org.junit.Test;

public class IfNodeTest extends AbstractCompilerTest {

    @Test
    public void testIfNodeIsProcessed() throws Exception {
        compile(
                "if 1\n"
                        + "  rrc\n"
                        + "endif"
        );

        assertProgram(
                0x0F
        );
    }

    @Test
    public void testIfNodeIsNotProcessed() throws Exception {
        compile(
                "if 0\n"
                        + "  rrc\n"
                        + "endif"
        );

        assertProgram();
    }

    @Test
    public void testIfNoteIsProcessedForNegativeExpression() throws Exception {
        compile(
                "if -1\n"
                        + "  rrc\n"
                        + "endif"
        );

        assertProgram(
                0x0F
        );
    }

    @Test
    public void testIfCanEvaluateBackwardReferenceInExpression() throws Exception {
        compile(
                "present equ 1\n"
                        + "if present\n"
                        + "  rrc\n"
                        + "endif\n"
        );

        assertProgram(
                0x0F
        );
    }

    @Test(expected = Exception.class)
    public void testIfCannotRedefineIdentifierInside() throws Exception {
        compile(
                "text: db 6\n"
                        + "if 554\n"
                        + "  text: db 5\n"
                        + "endif"
        );
    }

    @Test
    public void testIfBlockStaysOnItsPlace() throws Exception {
        compile("db 1\nif later\nhere: db 2\nendif\ndb 3\ndb here\nlater equ 1");
        assertProgram(1, 2, 3, 1);
    }
}
