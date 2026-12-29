/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

public class MacroTest extends AbstractCommonTest {
    public MacroTest(Dialect dialect) {
        super(dialect);
    }

    @Test(expected = Exception.class)
    public void testCannotRedefineIdentifierInMacro() {
        compile(
                "hello: db 0\n"
                        + "shrt macro\n"
                        + "  hello equ 0Fh\n"
                        + "endm\n"
                        + "shrt\n"
        );
    }

    @Test(expected = Exception.class)
    public void testMacroAlreadyDefined() {
        compile(
                "shrt macro\nendm\n"
                        + "shrt macro\nendm\n"
        );
    }

    @Test(expected = Exception.class)
    public void testCallUndefinedMacro() {
        compile("shrt 1,2\n");
    }
}
