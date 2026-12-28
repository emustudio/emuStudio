/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.parser;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.Utils;
import net.emustudio.plugins.compiler.asm.ast.Program;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Test of syntax which is the same in all dialects.
 */
@RunWith(Parameterized.class)
public abstract class AbstractCommonParserTest {
    private final Dialect dialect;

    protected AbstractCommonParserTest(Dialect dialect) {
        this.dialect = dialect;
    }

    @Parameterized.Parameters(name = "{0}")
    public static Dialect[] dialects() {
        return Dialect.values();
    }

    protected Program parseProgram(String program) {
        return Utils.parseProgram(dialect, program);
    }

    protected void assertTokenTypes(String variation, int... expectedTypes) {
        Utils.assertTokenTypes(dialect, variation, expectedTypes);
    }

    protected void assertTokenTypesIgnoreCase(String base, int... expectedTypes) {
        Utils.assertTokenTypesIgnoreCase(dialect, base, expectedTypes);
    }
}
