/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class DataTest extends AbstractCompilerTest {

    @Test
    public void testDBwithNegativeValueWorks() throws Exception {
        compile(
                "db -1"
        );
        assertProgram(
                0xFF, 0
        );
    }

    @Test(expected = Exception.class)
    public void testDBwithNegativeValueHigherLowerThanMinus127doesNotWork() throws Exception {
        compile(
                "db -1299"
        );
    }

    @Test
    public void testDBallocatesOneByte() throws Exception {
        compile(
                "db 10\nmov a,b\n"
        );
        assertProgram(
                10, 0x78
        );
    }

    @Test(expected = Exception.class)
    public void testDBbiggerThan255DoesNotWork() throws Exception {
        compile(
                "db 256\n"
        );
    }

    @Test
    public void testDBseveralBytesWork() throws Exception {
        compile(
                "db 255,1,2\n"
        );
        assertProgram(
                0xFF, 1, 2
        );
    }

    @Test
    public void testDBWithInstruction() throws Exception {
        compile(
                "db inr A\n"
        );

        assertProgram(
                0x3C
        );
    }

    @Test
    public void testDBliteral() throws Exception {
        compile(
                "db 'if'\n"
        );

        assertProgram(
                'i', 'f'
        );
    }

    @Test
    public void testDBshortLiteral() throws Exception {
        compile(
                "db 'i'\n"
        );

        assertProgram(
                'i'
        );
    }

    @Test
    public void testDWwithNegativeValueWorks() throws Exception {
        compile(
                "dw -1"
        );
        assertProgram(
                0xFF, 0xFF, 0
        );
    }

    @Test(expected = Exception.class)
    public void testDWwithNegativeValueHigherLowerThanMinus3768doesNotWork() throws Exception {
        compile(
                "dw -32769"
        );
    }

    @Test
    public void testDWallocatesTwoBytesInLittleEndian() throws Exception {
        compile(
                "dw 10\nmov a,b\n"
        );
        assertProgram(
                10, 0, 0x78
        );
    }

    @Test
    public void testDWseveralValuesWork() throws Exception {
        compile(
                "dw 10,4\nmov a,b\n"
        );
        assertProgram(
                10, 0, 4, 0, 0x78
        );
    }

    @Test(expected = Exception.class)
    public void testDWmoreThanFFFFdoesNotWork() throws Exception {
        compile(
                "dw 10000h\nmov a,b\n"
        );
    }

    @Test(expected = Exception.class)
    public void testDW_ValueTooBig() throws Exception {
        compile(
                "org 0FFFFh\n"
                        + "rrc\n"
                        + "test:\n"
                        + "dw test"
        );
    }

    @Test(expected = Exception.class)
    public void testDSwithNegativeValueDoesNotWork() throws Exception {
        compile(
                "ds -1"
        );
    }

    @Test
    public void testDSbreaksPreviousMemoryContent() throws Exception {
        compile(
                "ds 2\n" + "now: mov a,b\n"
        );

        assertProgram(
                0x0, 0x0, 0x78
        );
        assertTrue(isInProgram(0));
        assertTrue(isInProgram(1));
    }

    @Test
    public void testJumpBackwardWithDSamong() throws Exception {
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

    @Test
    public void testDbOrdering() throws Exception {
        compile("db 186, \"Hello\", 186, 10, 13");
        assertProgram(
                186, 'H', 'e', 'l', 'l', 'o', 186, 10, 13
        );
    }

    @Test
    public void testForwardReferenceKeepsOrderOfItems() throws Exception {
        compile("db 'ab', five, 'c'\ndw five, 1\nfive equ 5");
        assertProgram('a', 'b', 5, 'c', 5, 0, 1, 0);
    }

    @Test
    public void testItemAfterInstructionHasSizeOfData() throws Exception {
        compile("db rst 0, 5\nhere: db here");
        assertProgram(0xC7, 5, 2);
    }
}
