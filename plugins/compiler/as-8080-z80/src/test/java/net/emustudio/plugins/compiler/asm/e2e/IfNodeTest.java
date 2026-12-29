/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class IfNodeTest extends AbstractCommonTest {
    public IfNodeTest(Dialect dialect) {
        super(dialect);
    }

    @Test(expected = Exception.class)
    public void testIfCannotRedefineIdentifierInside() {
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

    @Test
    public void testElseInSkippedBlockIsAnError() {
        assertThrows(RuntimeException.class, () -> compile("if 0\ndb 1\nELSE\ndb 2\nendif"));
        assertEquals("ELSE is not supported", firstError().getText());
        assertEquals(3, firstError().getPosition().orElseThrow().getLine());
    }
}
