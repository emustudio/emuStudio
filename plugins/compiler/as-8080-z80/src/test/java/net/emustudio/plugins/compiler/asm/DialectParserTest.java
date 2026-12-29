/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.CompileException;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DialectParserTest {

    @Test
    public void testSyntaxErrorMentionsOnlyTokensOfItsDialect() {
        String i8080 = syntaxError(Dialect.I8080, "'text'");
        assertTrue(i8080, i8080.contains("'mov'"));
        assertFalse(i8080, i8080.contains("'ld'"));

        String z80 = syntaxError(Dialect.Z80, "'text'");
        assertTrue(z80, z80.contains("'ld'"));
        assertFalse(z80, z80.contains("'mov'"));
    }

    private static String syntaxError(Dialect dialect, String source) {
        return assertThrows(CompileException.class, () -> Utils.parse(dialect, source)).getMessage();
    }
}
