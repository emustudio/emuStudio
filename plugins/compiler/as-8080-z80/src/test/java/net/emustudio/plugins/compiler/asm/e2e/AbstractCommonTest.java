/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Test of behavior which is the same in all dialects.
 */
@RunWith(Parameterized.class)
public abstract class AbstractCommonTest extends AbstractCompilerTest {

    protected AbstractCommonTest(Dialect dialect) {
        super(dialect);
    }

    @Parameterized.Parameters(name = "{0}")
    public static Dialect[] dialects() {
        return Dialect.values();
    }
}
