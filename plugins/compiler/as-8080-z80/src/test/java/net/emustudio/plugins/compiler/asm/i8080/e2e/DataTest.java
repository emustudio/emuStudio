/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

public class DataTest extends AbstractCompilerTest {
    public DataTest() {
        super(Dialect.I8080);
    }

    @Test
    public void testDBallocatesOneByte() {
        compile("db 10\nmov a,b\n");
        assertProgram(10, 0x78);
    }

    @Test
    public void testDBWithInstruction() {
        compile("db inr A\n");
        assertProgram(0x3C);
    }

    @Test
    public void testDWallocatesTwoBytesInLittleEndian() {
        compile("dw 10\nmov a,b\n");
        assertProgram(10, 0, 0x78);
    }

    @Test
    public void testDWseveralValuesWork() {
        compile(
                "dw 10,4\nmov a,b\n"
        );
        assertProgram(
                10, 0, 4, 0, 0x78
        );
    }

    @Test(expected = Exception.class)
    public void testDWmoreThanFFFFdoesNotWork() {
        compile("dw 10000h\nmov a,b\n");
    }

    @Test(expected = Exception.class)
    public void testDW_ValueTooBig() {
        compile(
                "org 0FFFFh\n"
                        + "rrc\n"
                        + "test:\n"
                        + "dw test"
        );
    }

    @Test
    public void storagePublishesExplicitZeroBytes() {
        compile("ds 2\n" + "now: mov a,b\n");
        assertEquals(Map.of(0, (byte) 0, 1, (byte) 0, 2, (byte) 0x78), compiledBytes());
    }

    @Test
    public void testJumpBackwardWithDSamong() {
        compile(
                "ds 2\n" +
                        "now: mov a,b\n" +
                        "ds 2\n" +
                        "cpi 'C'\n" +
                        "jz now\n" +
                        "ler: mov m, a"
        );
        assertProgram(
                0, 0, 0x78, 0, 0, 0xFE, 0x43, 0xCA, 0x02, 0x00, 0x77
        );
    }
}
