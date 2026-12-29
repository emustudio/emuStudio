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
    public void testElse() throws Exception {
        for (int condition = 0; condition < 2; condition++) {
            compile("if " + condition + "\nx: db 1\nELSE\nx: db 2\nendif\ndb 3");
            assertProgram(condition == 0 ? 2 : 1, 3);
        }
    }

    @Test
    public void testElseBelongsToTheNearestIf() throws Exception {
        compile("if 0\nif 1\ndb 1\nelse\ndb 2\nendif\nelse\nif 0\ndb 3\nelse\ndb 4\nendif\nendif");
        assertProgram(4);
    }

    @Test
    public void testElseInMacroAndRepeat() throws Exception {
        compile("sign macro x\nif x\ndb 1\nelse\ndb 2\nendif\nendm\nsign 0\nsign 1\n"
                + "dup 2, i\nif i : db 3 : else : db 4 : endif\nedup");
        assertProgram(2, 1, 4, 3);
    }

    @Test
    public void testElseWithForwardCondition() throws Exception {
        compile("if later\ndb 1\nelse\ndb 2, 3\nendif\nhere: db here\nlater equ 0");
        assertProgram(2, 3, 2);
    }

    @Test
    public void testSkippedPartsAreNotParsed() throws Exception {
        compile("if 0\ndb \"unfinished\nelse\ndb 1\nendif\nif 1\ndb 2\nelse\n??? nonsense\nendif");
        assertProgram(1, 2);
    }

    @Test
    public void testInvalidElse() {
        assertElseError("db 1\nelse\ndb 2", 2, "ELSE without IF");
        assertElseError("if 1\ndb 1\nelse\ndb 2\nelse\ndb 3\nendif", 5, "Duplicate ELSE");
        assertElseError("if 0\ndb 1\nelse if 1\ndb 2\nendif", 3, "ELSE must be a separate statement without a label");
    }

    private void assertElseError(String source, int line, String message) {
        assertThrows(message, RuntimeException.class, () -> compile(source));
        assertEquals(message, firstError().getText());
        assertEquals(line, firstError().getPosition().orElseThrow().getLine());
    }
}
