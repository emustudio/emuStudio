/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

public class DataTest extends AbstractCompilerTest {
    public DataTest() {
        super(Dialect.Z80);
    }

    @Test
    public void testDBallocatesOneByte() {
        compile(
                "db 10\nld a,b\n"
        );
        assertProgram(
                10, 0x78
        );
    }

    @Test
    public void testDBWithInstruction() {
        compile(
                "db inc A\n"
        );

        assertProgram(
                0x3C
        );
    }

    @Test
    public void testDWallocatesTwoBytesInLittleEndian() {
        compile(
                "dw 10\nld a,b\n"
        );
        assertProgram(
                10, 0, 0x78
        );
    }

    @Test
    public void testDWseveralValuesWork() {
        compile(
                "dw 10,4\nld a,b\n"
        );
        assertProgram(
                10, 0, 4, 0, 0x78
        );
    }

    @Test(expected = Exception.class)
    public void testDWmoreThanFFFFdoesNotWork() {
        compile(
                "dw 10000h\nld a,b\n"
        );
    }

    @Test(expected = Exception.class)
    public void testDW_ValueTooBig() {
        compile(
                "org 0FFFFh\n"
                        + "rrca\n"
                        + "test:\n"
                        + "dw test"
        );
    }

    @Test
    public void storagePublishesExplicitZeroBytes() {
        compile(
                "ds 2\n" + "now: ld a,b\n"
        );

        assertEquals(Map.of(0, (byte) 0, 1, (byte) 0, 2, (byte) 0x78), compiledBytes());
    }

    @Test
    public void testJumpBackwardWithDSamong() {
        compile(
                "ds 2\n" +
                        "now: ld a,b\n" +
                        "ds 2\n" +
                        "cp 'C'\n" +
                        "jp z, now\n" +
                        "ler: ld (HL), a"
        );

        assertProgram(
                0, 0, 0x78, 0, 0, 0xFE, 0x43, 0xCA, 0x02, 0x00, 0x77
        );
    }

    @Test
    public void testDbLabelAddressAfterOrg() {
        compile("ld hl, hello\norg 0x5\nreti\nhello: db \"Hello\", 10, 13, 0");
        assertProgram(0x21, 7, 0, 0, 0, 0xED, 0x4D, 'H', 'e', 'l', 'l', 'o', 10, 13, 0);
    }
}
