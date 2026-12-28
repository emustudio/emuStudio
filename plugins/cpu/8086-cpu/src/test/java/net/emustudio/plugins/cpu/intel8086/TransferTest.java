/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class TransferTest extends InstructionsTest {
    public TransferTest(String model) {
        super(model);
    }

    @Test
    public void testMOV() {
        check(r -> {
        }, r -> expectRegister(AX, 0x1234), 0xb8, 0x34, 0x12);
        check(r -> {
            r.setSegment(ES, 0x20);
            r.storeWord(0x200 + SOURCE, 0xabcd);
        }, r -> expectRegister(AX, 0xabcd), 0x26, 0xa1, SOURCE & 0xff, SOURCE >>> 8);
    }

    @Test
    public void disassemblyCapturesTheSegmentOverrideAndOriginalEncoding() throws Exception {
        memory.load(CODE, 0x26, 0xa1, 0x34, 0x12);
        DecodedInstruction load = cpu.getDecoder().decode(CODE);

        memory.load(CODE, 0x2e, 0xa3, 0x78, 0x56);
        DecodedInstruction store = cpu.getDecoder().decode(CODE);

        assertEquals("ES: MOV AX, [1234h]", load.getText());
        assertArrayEquals(new byte[]{0x26, (byte) 0xa1, 0x34, 0x12}, load.getOpcode());
        assertEquals("CS: MOV [5678h], AX", store.getText());
        assertArrayEquals(new byte[]{0x2e, (byte) 0xa3, 0x78, 0x56}, store.getOpcode());
    }

    @Test
    public void testXCHG() {
        check(r -> {
            r.setRegister(AX, 0x1234);
            r.setRegister(BX, 0xabcd);
        }, r -> {
            expectRegister(AX, 0xabcd);
            expectRegister(BX, 0x1234);
        }, 0x93);
    }

    @Test
    public void testLEA() {
        check(r -> {
            r.setRegister(BP, 0x1234);
            r.setRegister(SI, 0x0010);
            r.setSegment(SS, 0x100);
        }, r -> expectRegister(AX, 0x1240), 0x8d, 0x42, 0xfc);
    }

    @Test
    public void testLDS() {
        loadFarPointer(0xc5, DS);
    }

    @Test
    public void testLES() {
        loadFarPointer(0xc4, ES);
    }

    @Test
    public void testXLAT() {
        check(r -> {
            r.setRegister(AX, 0x1202);
            r.setRegister(BX, SOURCE);
            memory.write(SOURCE + 2, (byte) 0xef);
        }, r -> expectRegister(AX, 0x12ef), 0xd7);
    }

    @Test
    public void testCBW() {
        accumulator(0x1280, CF, 0xff80, CF, 0, 0x98);
    }

    @Test
    public void testCWD() {
        check(r -> r.setRegister(AX, 0x8000), r -> expectRegister(DX, 0xffff), 0x99);
    }

    @Test
    public void testLAHF() {
        accumulator(0x0034, CF | ZF | OF, 0x4334, CF | ZF | OF, 0, 0x9f);
    }

    @Test
    public void testSAHF() {
        accumulator(0x8100, OF | ZF, 0x8100, OF | SF | CF, ZF, 0x9e);
    }

    @Test
    public void testPUSH() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.setRegister(AX, 0x1234);
        }, r -> {
            expectRegister(SP, STACK - 2);
            verifier.checkMemoryTwoBytes(STACK - 2, 0x1234);
        }, 0x50);
    }

    @Test
    public void testPOP() {
        check(r -> {
            r.setRegister(SP, 0xffff);
            memory.write(0xffff, (byte) 0x34);
            memory.write(0, (byte) 0x12);
        }, r -> {
            expectRegister(AX, 0x1234);
            expectRegister(SP, 1);
        }, 0x58);
    }

    @Test
    public void testPUSHF() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.setFlags(CF | ZF);
        }, r -> verifier.checkMemoryTwoBytes(STACK - 2, 0xf043), 0x9c);
    }

    @Test
    public void testPOPF() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.storeWord(STACK, 0x0801);
        }, r -> {
            assertEquals(0xf803, r.getFlags());
            expectRegister(SP, STACK + 2);
        }, 0x9d);
    }

    @Test
    public void testIN() {
        accumulator(0x1200, 0, 0x12a5, 0, 0, 0xe4, 0x20);
    }

    @Test
    public void testOUT() {
        check(r -> r.setRegister(AX, 0x12a5), r -> {
            assertEquals(0x20, outputPort);
            assertEquals(0xa5, outputValue);
        }, 0xe6, 0x20);
    }

    private void loadFarPointer(int opcode, int segment) {
        check(r -> {
            r.storeWord(SOURCE, 0xabcd);
            r.storeWord(SOURCE + 2, 0x1234);
        }, r -> {
            expectRegister(AX, 0xabcd);
            assertEquals(0x1234, r.getSegment(segment));
        }, opcode, 0x06, SOURCE & 0xff, SOURCE >>> 8);
    }
}
