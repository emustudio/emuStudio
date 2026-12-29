/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class InstrExprTest extends AbstractCompilerTest {
    public InstrExprTest() {
        super(Dialect.Z80);
    }

    @Test(expected = Exception.class)
    public void testDivisionByZeroReportsError() {
        compile("LD A, 1 / 0");
    }

    @Test
    public void testJump() {
        compile(
                "JP EXAMPLE\n" +
                        "RST 00H\n" +
                        "EXAMPLE:\n" +
                        "ld A,01H"
        );

        assertProgram(
                0xC3, 0x04, 0x00, 0xC7, 0x3E, 0x01
        );
    }

    @Test
    public void testRelativeJumpLabel() {
        compile(
                "ld A,01H\n" +
                        "jr z, EXAMPLE\n" +
                        "RST 00H\n" +
                        "EXAMPLE:\n" +
                        "halt"
        );

        assertProgram(
                0x3E, 0x01, 0x28, 0x01, 0xC7, 0x76
        );
    }

    @Test
    public void testRelativeJumpCurrentAddress() {
        compile("halt\njr $"); // infinite loop
        assertProgram(0x76, 0x18, (byte) -2);
    }

    @Test
    public void testRelativeJumpExact() {
        compile("halt\ndjnz $+0x20"); // if it is complex expression, treat it like exact value
        assertProgram(0x76, 0x10, 0x21);
    }

    @Test
    public void testCP() {
        compile("cp '9' + 1");
        assertProgram(0xFE, '9' + 1);
    }

    @Test
    public void testForwardCall() {
        compile("call sample\n" +
                "label: db 'hello'\n" +
                "sample: halt");
        assertProgram(0xCD, 0x08, 0x00, 'h', 'e', 'l', 'l', 'o', 0x76);
    }

    @Test
    public void testDivisionByZeroIsAnError() {
        for (String operator : new String[]{"/", "mod", "%"}) {
            messages.clear();
            assertThrows(RuntimeException.class, () -> compile("nop\nld a, 1 " + operator + " zero\nzero equ 0"));

            assertEquals(1, messages.stream().filter(m -> m.getType() == CompilerMessage.Type.ERROR).count());
            assertTrue(firstError().getText().contains("Division by zero"));
            assertEquals(2, firstError().getPosition().orElseThrow().getLine());
        }
    }

    @Test
    public void testLabelUsedAsAddressAndAsRelativeAddress() {
        compile("org 990\nstart: djnz start\njr start\ncall start\njr stop\nstop: halt");

        byte[] program = Arrays.copyOfRange(memory(), 990, 1000);
        assertArrayEquals(new byte[]{
                0x10, (byte) 0xFE, 0x18, (byte) 0xFC, (byte) 0xCD, (byte) 0xDE, 0x03, 0x18, 0x00, 0x76
        }, program);
    }

    @Test
    public void testRelativeJumpLimits() {
        compile("start: ds 126\njr start");
        assertEquals((byte) 0x80, memory()[127]);

        compile("jr stop\nds 127\nstop: halt");
        assertEquals(0x7F, memory()[1]);
    }

    @Test
    public void testTooFarRelativeJumpIsAnError() {
        for (String program : new String[]{"start: ds 127\njr start", "nop\njr stop\nds 128\nstop: halt"}) {
            messages.clear();
            assertThrows(RuntimeException.class, () -> compile(program));
            assertTrue(firstError().getText().contains("Relative jump is out of range"));
            assertEquals(2, firstError().getPosition().orElseThrow().getLine());
        }
    }

    @Test
    public void testNegativeDisplacement() {
        compile("ld a, (ix-5)\nld (iy - 2*3), 1\nset 0, (ix-1)\ninc (iy-later)\nlater equ 2");
        assertProgram(
                0xDD, 0x7E, 0xFB, 0xFD, 0x36, 0xFA, 0x01, 0xDD, 0xCB, 0xFF, 0xC6, 0xFD, 0x34, 0xFE
        );
    }

    @Test
    public void testTooBigValueIsReportedWhereTheNameIsUsed() {
        assertThrows(RuntimeException.class, () -> compile("big equ 1000h\nnop\nld a, big"));
        assertEquals(3, firstError().getPosition().orElseThrow().getLine());
    }

    @Test
    public void testDisplacementNegatesOnlyFirstTerm() {
        compile("ld a, (ix - 2 - 1)\nld a, (ix - 2*3 + 1)\nld a, (ix - (2 - 1))");
        assertProgram(0xDD, 0x7E, 0xFD, 0xDD, 0x7E, 0xFB, 0xDD, 0x7E, 0xFF);
    }

    @Test
    public void testDisplacementLimits() {
        compile("ld a, (ix+127)\nset 0, (iy-128)");
        assertProgram(0xDD, 0x7E, 0x7F, 0xFD, 0xCB, 0x80, 0xC6);

        assertErrorOnSecondLine("ld a, (ix+128)", "out of bounds");
        assertErrorOnSecondLine("ld (iy-129), 1", "out of bounds");
        assertErrorOnSecondLine("rlc (ix+200), b", "out of bounds");
    }

    @Test
    public void testNegativeBitNumberIsAnError() {
        assertErrorOnSecondLine("bit -1, a", "out of bounds");
    }

    @Test
    public void testCharactersAsWordOperand() {
        compile("ld hl, 'A'\nld bc, 'AB'\nld ix, 'A'\nld de, ('A')\njp 'A'\nhalt");
        assertProgram(
                0x21, 0x41, 0x00, 0x01, 0x41, 0x42, 0xDD, 0x21, 0x41, 0x00, 0xED, 0x5B, 0x41, 0x00, 0xC3, 0x41, 0x00, 0x76
        );
        assertErrorOnSecondLine("ld hl, 'ABC'", "bigger than expected");
    }

    @Test
    public void testInstructionsWhichDoNotExist() {
        for (String instruction : new String[]{
                "add ix, iy", "add iy, ix", "ld ixh, iyl", "ld iyl, ixh", "ld ixl, iyl"}) {
            assertErrorOnSecondLine(instruction, "both IX and IY");
        }
        assertErrorOnSecondLine("out (c), 5", "only 0");

        compile("add ix, ix\nadd iy, iy\nld ixh, ixl\nld iyl, iyh\nout (c), 0");
        assertProgram(0xDD, 0x29, 0xFD, 0x29, 0xDD, 0x65, 0xFD, 0x6C, 0xED, 0x71);
    }

    private void assertErrorOnSecondLine(String statement, String text) {
        assertThrows(RuntimeException.class, () -> compile("nop\n" + statement));
        assertTrue(firstError().getText(), firstError().getText().contains(text));
        assertEquals(2, firstError().getPosition().orElseThrow().getLine());
    }
}
