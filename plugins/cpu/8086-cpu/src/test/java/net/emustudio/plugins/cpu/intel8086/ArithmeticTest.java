/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import org.junit.Test;

public class ArithmeticTest extends InstructionsTest {
    public ArithmeticTest(String model) {
        super(model);
    }

    @Test
    public void testADD() {
        accumulatorImmediate(0x05, 0x7fff, 1, 0, 0x8000, OF | SF | AF | PF, CF | ZF);
    }

    @Test
    public void testADC() {
        accumulatorImmediate(0x15, 0xffff, 0, CF, 0, CF | AF | ZF | PF, OF | SF);
    }

    @Test
    public void testSUB() {
        accumulatorImmediate(0x2d, 0x8000, 1, 0, 0x7fff, OF | AF | PF, CF | SF | ZF);
    }

    @Test
    public void testSBB() {
        accumulatorImmediate(0x1d, 0, 0, CF, 0xffff, CF | AF | SF | PF, OF | ZF);
    }

    @Test
    public void testCMP() {
        accumulatorImmediate(0x3d, 0x1234, 0x1234, 0, 0x1234, ZF | PF, CF | OF | SF);
    }

    @Test
    public void testAND() {
        accumulatorImmediate(0x25, 0xaaff, 0x0ff0, CF | OF, 0x0af0, PF, CF | OF | SF | ZF);
    }

    @Test
    public void testOR() {
        accumulatorImmediate(0x0d, 0x7f00, 0x8034, CF | OF, 0xff34, SF, CF | OF | PF | ZF);
    }

    @Test
    public void testXOR() {
        accumulatorImmediate(0x35, 0x1234, 0x1234, CF | OF, 0, ZF | PF, CF | OF | SF);
    }

    @Test
    public void testTEST() {
        accumulatorImmediate(0xa9, 0x00ff, 0xff00, CF | OF, 0x00ff, ZF | PF, CF | OF | SF);
    }

    @Test
    public void testINC() {
        accumulator(0x7fff, CF, 0x8000, CF | OF | SF, ZF, 0x40);
    }

    @Test
    public void testDEC() {
        accumulator(0x8000, 0, 0x7fff, OF | AF, CF | SF | ZF, 0x48);
    }

    @Test
    public void testNEG() {
        accumulator(0x8000, 0, 0x8000, CF | OF | SF, ZF, 0xf7, 0xd8);
    }

    @Test
    public void testNOT() {
        accumulator(0x1234, CF | OF, 0xedcb, CF | OF, ZF, 0xf7, 0xd0);
    }

    @Test
    public void testMUL() {
        accumulatorAndBl(0x12, 0x10, 0x0120, CF | OF, 0, 0xe3);
    }

    @Test
    public void testIMUL() {
        accumulatorAndBl(0xf0, 4, 0xffc0, 0, CF | OF, 0xeb);
    }

    @Test
    public void testDIV() {
        accumulatorAndBl(0x0100, 0x10, 0x0010, 0, 0, 0xf3);
    }

    @Test
    public void testIDIV() {
        accumulatorAndBl(0xfff9, 3, 0xfffe, 0, 0, 0xfb);
    }

    @Test
    public void testAAA() {
        accumulator(0x010b, 0, 0x0201, CF | AF, 0, 0x37);
    }

    @Test
    public void testAAS() {
        accumulator(0x020b, 0, 0x0105, CF | AF, 0, 0x3f);
    }

    @Test
    public void testDAA() {
        accumulator(0x009a, 0, 0, CF | AF | ZF | PF, SF, 0x27);
        accumulator(0x009a, AF, 0x00a0, AF | SF | PF, CF | ZF, 0x27);
    }

    @Test
    public void testDAS() {
        accumulator(0x00a0, CF, 0x0040, CF, AF | SF | ZF, 0x2f);
    }

    @Test
    public void testAAM() {
        accumulator(42, 0, 0x0402, 0, SF | ZF | PF, 0xd4, 10);
    }

    @Test
    public void testAAD() {
        accumulator(0x0402, 0, 42, 0, SF | ZF | PF, 0xd5, 10);
    }

    @Test
    public void testROL() {
        accumulator(0x81, 0, 0x03, CF | OF, 0, 0xd0, 0xc0);
    }

    @Test
    public void testROR() {
        accumulator(0x81, 0, 0xc0, CF, OF, 0xd0, 0xc8);
    }

    @Test
    public void testRCL() {
        accumulator(0x80, CF, 0x01, CF | OF, 0, 0xd0, 0xd0);
    }

    @Test
    public void testRCR() {
        accumulator(0x01, CF, 0x80, CF | OF, 0, 0xd0, 0xd8);
    }

    @Test
    public void testSHL() {
        accumulator(0x81, 0, 0x02, CF | OF, SF | ZF | PF, 0xd0, 0xe0);
    }

    @Test
    public void testSHR() {
        accumulator(0x81, 0, 0x40, CF | OF, SF | ZF | PF, 0xd0, 0xe8);
    }

    @Test
    public void testSAR() {
        accumulator(0x81, 0, 0xc0, CF | SF | PF, OF | ZF, 0xd0, 0xf8);
    }

    @Test
    public void testSETMO() {
        accumulator(0x1234, CF | OF, 0xffff, SF | PF, CF | OF | ZF, 0xd1, 0xf0);
    }

    @Test
    public void testSETMOC() {
        check(r -> r.setRegister(CX, 2), r -> expectRegister(AX, 0xff), 0xd2, 0xf0);
        check(r -> r.setRegister(AX, 0x1234), r -> expectRegister(AX, 0x1234), 0xd2, 0xf0);
    }

    @Test
    public void testSALC() {
        accumulator(0xab00, CF, 0xabff, CF, 0, 0xd6);
    }

    private void accumulatorImmediate(int opcode, int input, int operand, int flags, int expected, int set, int clear) {
        accumulator(input, flags, expected, set, clear, opcode, operand & 0xff, operand >>> 8);
    }

    private void accumulatorAndBl(int input, int operand, int expected, int set, int clear, int modrm) {
        check(r -> {
            r.setRegister(AX, input);
            r.setRegister(BX, operand);
        }, r -> {
            expectRegister(AX, expected);
            verifier.checkFlags(set);
            verifier.checkNotFlags(clear);
        }, 0xf6, modrm);
    }
}
