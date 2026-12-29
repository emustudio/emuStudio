/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.e2e;

import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import static org.junit.Assert.*;

public class InstrExprTest extends AbstractCompilerTest {
    public InstrExprTest() {
        super(Dialect.I8080);
    }

    @Test(expected = Exception.class)
    public void testDivisionByZeroReportsError() {
        compile("MVI A, 1 / 0");
    }

    @Test
    public void testRST() {
        compile(
                "JMP EXAMPLE\n" +
                        "RST 00H\n" +
                        "EXAMPLE:\n" +
                        "MVI A,01H"
        );

        assertProgram(
                0xC3, 0x04, 0x00, 0xC7, 0x3E, 0x01
        );
    }

    @Test
    public void testCPI() {
        compile("cpi '9' + 1");
        assertProgram(0xFE, '9' + 1);
    }

    @Test
    public void testForwardCall() {
        compile("call sample\n" +
                "label: db 'hello'\n" +
                "sample: hlt");
        assertProgram(0xCD, 0x08, 0x00, 'h', 'e', 'l', 'l', 'o', 0x76);
    }

    @Test
    public void testDivisionByZeroIsAnError() {
        for (String operator : new String[]{"/", "mod", "%"}) {
            messages.clear();
            assertThrows(Exception.class, () -> compile("nop\nmvi a, 1 " + operator + " zero\nzero equ 0"));

            assertEquals(1, messages.stream().filter(m -> m.getType() == CompilerMessage.Type.ERROR).count());
            assertTrue(firstError().getText().contains("Division by zero"));
            assertEquals(2, firstError().getPosition().orElseThrow().getLine());
        }
    }

    @Test
    public void testTooBigValueIsReportedWhereTheNameIsUsed() {
        assertThrows(RuntimeException.class, () -> compile("big equ 1000h\nnop\nmvi a, big"));
        assertEquals(3, firstError().getPosition().orElseThrow().getLine());
    }
}
