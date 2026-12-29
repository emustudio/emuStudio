/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

public class DataTest extends AbstractCommonTest {
    public DataTest(Dialect dialect) {
        super(dialect);
    }

    @Test
    public void testDBwithNegativeValueWorks() {
        compile("db -1");
        assertProgram(0xFF, 0);
    }

    @Test(expected = Exception.class)
    public void testDBwithNegativeValueHigherLowerThanMinus127doesNotWork() {
        compile("db -1299");
    }

    @Test(expected = Exception.class)
    public void testDBbiggerThan255DoesNotWork() {
        compile("db 256\n");
    }

    @Test
    public void testDBseveralBytesWork() {
        compile("db 255,1,2\n");
        assertProgram(0xFF, 1, 2);
    }

    @Test
    public void testDBliteral() {
        compile("db 'if'\n");
        assertProgram('i', 'f');
    }

    @Test
    public void testDBshortLiteral() {
        compile("db 'i'\n");
        assertProgram('i');
    }

    @Test
    public void testDWwithNegativeValueWorks() {
        compile("dw -1");
        assertProgram(0xFF, 0xFF, 0);
    }

    @Test(expected = Exception.class)
    public void testDWwithNegativeValueHigherLowerThanMinus3768doesNotWork() {
        compile("dw -32769");
    }

    @Test
    public void negativeStorageMovesTheAddressBackWithoutEmitting() {
        compile("db 4, 5\nds -1\ndb 6");

        assertProgram(4, 6);
    }

    @Test
    public void testDbOrdering() {
        compile("db 186, \"Hello\", 186, 10, 13");
        assertProgram(186, 'H', 'e', 'l', 'l', 'o', 186, 10, 13);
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
