/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

public class ConstantsAndVariablesTest extends AbstractCommonTest {
    public ConstantsAndVariablesTest(Dialect dialect) {
        super(dialect);
    }

    @Test(expected = Exception.class)
    public void testTwoSameConstantsDoNotWork() {
        compile(
                "here equ 0\nhere equ 1"
        );
    }

    @Test(expected = Exception.class)
    public void testCannotDefineConstantBecauseIdentifierIsAlreadyDefined() {
        compile(
                "here: db 4\nhere equ 1\n"
        );
    }
}
