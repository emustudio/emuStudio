/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

public class JumpTest extends AbstractCompilerTest {
    public JumpTest() {
        super(Dialect.Z80);
    }

    @Test
    public void testDjnzWithLabelOverOneByte() {
        String program = "ORG 990\nDL: LD IX,0\n" +
                "DJNZ DL\n";
        compile(program);
        assertProgramWithStart(
                990, 0xDD, 0x21, 0x00, 0x00, 0x10, -6
        );
    }

    @Test
    public void testJrWithLabelOverOneByte() {
        String program = "ORG 990\nDL: LD IX,0\n" +
                "jr DL\n";
        compile(program);
        assertProgramWithStart(
                990, 0xDD, 0x21, 0x00, 0x00, 0x18, -6
        );
    }
}
