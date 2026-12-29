/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class ControlTest extends InstructionsTest {
    public ControlTest(String model) {
        super(model);
    }

    @Test
    public void rejectsOverlongInstructionsAndDecodesFromTheNextByte() throws Exception {
        int[] encoding = new int[16];
        Arrays.fill(encoding, 0x26);
        encoding[15] = 0x90; // NOP after fifteen prefixes.
        memory.load(CODE, encoding);

        assertThrows(InvalidInstructionException.class, () -> cpu.getDecoder().decode(CODE));
        assertEquals(15, cpu.getDecoder().decode(CODE + 1).getLength());
        assertEquals("NOP", cpu.getDecoder().decode(CODE + 15).getText());

        encoding[13] = 0xb8; // MOV AX,imm16 with thirteen prefixes.
        memory.load(CODE, encoding);
        assertThrows(InvalidInstructionException.class, () -> cpu.getDecoder().decode(CODE));
        assertEquals(15, cpu.getDecoder().decode(CODE + 1).getLength());
    }

    @Test
    public void rejectsLongPrefixRunsBeforeRecursiveDecoding() {
        int[] prefixes = new int[8192];
        Arrays.fill(prefixes, 0x26);
        memory.load(CODE, prefixes);

        assertThrows(InvalidInstructionException.class, () -> cpu.getDecoder().decode(CODE));
    }

    @Test
    public void disassemblesAllPrefixesInOrder() throws Exception {
        assertDisassembled("REP ES: MOVSB", 0xf3, 0x26, 0xa4);
        assertDisassembled("CS: LOCK REPNE MOV AX, [BX]", 0x2e, 0xf0, 0xf2, 0x8b, 0x07);
    }

    @Test
    public void disassemblesBranchesRelativeToTheirStart() throws Exception {
        assertDisassembled("JMP SHORT $+0h", 0xeb, 0xfe);
        assertDisassembled("JE $+81h", 0x74, 0x7f);
        assertDisassembled("LOOP $-7Eh", 0xe2, 0x80);
        assertDisassembled("CS: JE $-1h", 0x2e, 0x74, 0xfc);
        assertDisassembled("CALL $-10h", 0xe8, 0xed, 0xff);
        assertDisassembled("JMP $+0ABCh", 0xe9, 0xb9, 0x0a);
        assertDisassembled("CMP BX, -2h", 0x83, 0xfb, 0xfe);
    }

    @Test
    public void testCLC() {
        flagInstruction(0xf8, CF, 0, CF);
    }

    @Test
    public void testSTC() {
        flagInstruction(0xf9, 0, CF, 0);
    }

    @Test
    public void testCMC() {
        flagInstruction(0xf5, CF, 0, CF);
        flagInstruction(0xf5, 0, CF, 0);
    }

    @Test
    public void testCLI() {
        flagInstruction(0xfa, IF, 0, IF);
    }

    @Test
    public void testSTI() {
        flagInstruction(0xfb, 0, IF, 0);
    }

    @Test
    public void testCLD() {
        flagInstruction(0xfc, DF, 0, DF);
    }

    @Test
    public void testSTD() {
        flagInstruction(0xfd, 0, DF, 0);
    }

    @Test
    public void testJO() {
        conditionalJump(0x70, OF, 0);
    }

    @Test
    public void testJNO() {
        conditionalJump(0x71, 0, OF);
    }

    @Test
    public void testJB() {
        conditionalJump(0x72, CF, 0);
    }

    @Test
    public void testJAE() {
        conditionalJump(0x73, 0, CF);
    }

    @Test
    public void testJE() {
        conditionalJump(0x74, ZF, 0);
    }

    @Test
    public void testJNE() {
        conditionalJump(0x75, 0, ZF);
    }

    @Test
    public void testJBE() {
        conditionalJump(0x76, CF, 0);
    }

    @Test
    public void testJA() {
        conditionalJump(0x77, 0, ZF);
    }

    @Test
    public void testJS() {
        conditionalJump(0x78, SF, 0);
    }

    @Test
    public void testJNS() {
        conditionalJump(0x79, 0, SF);
    }

    @Test
    public void testJP() {
        conditionalJump(0x7a, PF, 0);
    }

    @Test
    public void testJNP() {
        conditionalJump(0x7b, 0, PF);
    }

    @Test
    public void testJL() {
        conditionalJump(0x7c, SF, SF | OF);
    }

    @Test
    public void testJGE() {
        conditionalJump(0x7d, SF | OF, SF);
    }

    @Test
    public void testJLE() {
        conditionalJump(0x7e, ZF, 0);
    }

    @Test
    public void testJG() {
        conditionalJump(0x7f, 0, ZF);
    }

    @Test
    public void testJMP() {
        check(r -> {
        }, r -> assertEquals(CODE + 7, r.getPC()), 0xeb, 5);
        check(r -> {
        }, r -> assertEquals(0x21234, r.getPC()), 0xea, 0x34, 0x12, 0, 0x20);
    }

    @Test
    public void testCALL() {
        check(r -> r.setRegister(SP, STACK), r -> {
            assertEquals(CODE + 8, r.getPC());
            verifier.checkMemoryTwoBytes(STACK - 2, 3);
        }, 0xe8, 5, 0);
        check(r -> r.setRegister(SP, STACK), r -> {
            assertEquals(0x21234, r.getPC());
            verifier.checkMemoryTwoBytes(STACK - 4, 5);
            verifier.checkMemoryTwoBytes(STACK - 2, CODE >>> 4);
        }, 0x9a, 0x34, 0x12, 0, 0x20);
    }

    @Test
    public void testRET() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.storeWord(STACK, 0x1234);
        }, r -> {
            assertEquals(CODE + 0x1234, r.getPC());
            expectRegister(SP, STACK + 6);
        }, 0xc2, 4, 0);
    }

    @Test
    public void testRETF() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.storeWord(STACK, 0x1234);
            r.storeWord(STACK + 2, 0x2000);
        }, r -> {
            assertEquals(0x21234, r.getPC());
            expectRegister(SP, STACK + 4);
        }, 0xcb);
    }

    @Test
    public void testINT() {
        interrupt(0x21, IF, 0xcd, 0x21);
    }

    @Test
    public void testINT3() {
        interrupt(3, IF, 0xcc);
    }

    @Test
    public void testINTO() {
        interrupt(4, IF | OF, 0xce);
        check(r -> {
        }, r -> assertEquals(CODE + 1, r.getPC()), 0xce);
    }

    @Test
    public void testIRET() {
        check(r -> {
            r.setRegister(SP, STACK);
            r.storeWord(STACK, 0x1234);
            r.storeWord(STACK + 2, 0x2000);
            r.storeWord(STACK + 4, 0xf203);
        }, r -> {
            assertEquals(0x21234, r.getPC());
            assertEquals(0xf203, r.getFlags());
            expectRegister(SP, STACK + 6);
        }, 0xcf);
    }

    @Test
    public void testLOOPNE() {
        countedBranch(0xe0, 0, ZF);
    }

    @Test
    public void testLOOPE() {
        countedBranch(0xe1, ZF, 0);
    }

    @Test
    public void testLOOP() {
        check(r -> r.setRegister(CX, 2), r -> {
            assertEquals(CODE + 7, r.getPC());
            expectRegister(CX, 1);
        }, 0xe2, 5);
        check(r -> r.setRegister(CX, 1), r -> {
            assertEquals(CODE + 2, r.getPC());
            expectRegister(CX, 0);
        }, 0xe2, 5);
    }

    @Test
    public void testJCXZ() {
        check(r -> {
        }, r -> assertEquals(CODE + 7, r.getPC()), 0xe3, 5);
        check(r -> r.setRegister(CX, 1), r -> {
            assertEquals(CODE + 2, r.getPC());
            expectRegister(CX, 1);
        }, 0xe3, 5);
    }

    @Test
    public void testNOP() {
        accumulator(0x1234, CF | ZF, 0x1234, CF | ZF, 0, 0x90);
    }

    @Test
    public void testWAIT() {
        check(r -> {
        }, r -> assertEquals(CODE + 1, r.getPC()), 0x9b);
    }

    @Test
    public void testHLT() {
        check(r -> r.expectRunState(RunState.STATE_STOPPED_NORMAL), r -> {
            assertEquals(CODE + 1, r.getPC());
            assertTrue(cpu.getEngine().halted);
        }, 0xf4);
    }

    @Test
    public void testESC() {
        accumulator(0x1234, CF, 0x1234, CF, 0, 0xd8, 0xc0);
    }

    @Test
    public void escDisassemblyUsesTheAssemblerEscapeNumber() throws Exception {
        memory.load(CODE, 0xdb, 0xe3);
        assertEquals("ESC 1Ch, BX", cpu.getDecoder().decode(CODE).getText());

        memory.load(CODE, 0xdf, 0x06, 0x0b, 0x01);
        assertEquals("ESC 38h, [10Bh]", cpu.getDecoder().decode(CODE).getText());

        memory.load(CODE, 0xd8, 0xc0);
        assertEquals("ESC 00h, AX", cpu.getDecoder().decode(CODE).getText());
    }

    @Test
    public void disassembledNumbersStartWithDigit() throws Exception {
        assertDisassembled("MOV AL, [0ABCDh]", 0xa0, 0xcd, 0xab);
        assertDisassembled("MOV AH, 0FFh", 0xb4, 0xff);
        assertDisassembled("MOV BYTE PTR [BX+0ABCDh], 0Ah", 0xc6, 0x87, 0xcd, 0xab, 0x0a);
        assertDisassembled("JMP 0F000h:0E05Bh", 0xea, 0x5b, 0xe0, 0x00, 0xf0);
        assertDisassembled("MOV CH, 12h", 0xb5, 0x12);
    }

    @Test
    public void disassembledMemoryHasSizeWhenNoRegisterDeterminesIt() throws Exception {
        assertDisassembled("MOV BYTE PTR [BX], 12h", 0xc6, 0x07, 0x12);
        assertDisassembled("ADD BYTE PTR [1234h], 5h", 0x80, 0x06, 0x34, 0x12, 0x05);
        assertDisassembled("ADD WORD PTR [BX], 1234h", 0x81, 0x07, 0x34, 0x12);
        assertDisassembled("ROL WORD PTR [BP-2h], 1", 0xd1, 0x46, 0xfe);
        assertDisassembled("TEST BYTE PTR [SI], 1h", 0xf6, 0x04, 0x01);
        assertDisassembled("NOT WORD PTR [SI]", 0xf7, 0x14);
        assertDisassembled("DIV BYTE PTR [SI]", 0xf6, 0x34);
        assertDisassembled("INC BYTE PTR [BX]", 0xfe, 0x07);
        assertDisassembled("DEC WORD PTR [BX]", 0xff, 0x0f);
        assertDisassembled("ES: MOV WORD PTR [DI], 720h", 0x26, 0xc7, 0x05, 0x20, 0x07);

        assertDisassembled("INC CX", 0xff, 0xc1);
        assertDisassembled("MOV [BX], AL", 0x88, 0x07);
        assertDisassembled("CALL [BX]", 0xff, 0x17);
        assertDisassembled("JMP FAR [BX]", 0xff, 0x2f);
        assertDisassembled("PUSH [BX]", 0xff, 0x37);
    }

    @Test
    public void disassembledSignExtendedImmediateHasSign() throws Exception {
        assertDisassembled("ADD AX, 7Fh", 0x83, 0xc0, 0x7f);
        assertDisassembled("ADD AX, -80h", 0x83, 0xc0, 0x80);
        assertDisassembled("AND WORD PTR [BX-1h], -10h", 0x83, 0x67, 0xff, 0xf0);
        assertDisassembled("CMP BYTE PTR [BX], 0FFh", 0x80, 0x3f, 0xff);
    }

    private void assertDisassembled(String expected, int... encoding) throws Exception {
        memory.load(CODE, encoding);
        DecodedInstruction instruction = cpu.getDecoder().decode(CODE);
        assertEquals(expected, instruction.getText());
        assertEquals(CODE, instruction.getAddress());
        assertEquals(encoding.length, instruction.getLength());
        assertEquals(encoding.length, instruction.getOpcode().length);
    }

    private void flagInstruction(int opcode, int input, int set, int clear) {
        accumulator(0, input, 0, set, clear, opcode);
    }

    private void conditionalJump(int opcode, int takenFlags, int fallThroughFlags) {
        check(r -> r.setFlags(takenFlags), r -> assertEquals(CODE + 7, r.getPC()), opcode, 5);
        check(r -> r.setFlags(fallThroughFlags), r -> assertEquals(CODE + 2, r.getPC()), opcode, 5);
    }

    private void countedBranch(int opcode, int takenFlags, int fallThroughFlags) {
        check(r -> {
            r.setRegister(CX, 2);
            r.setFlags(takenFlags);
        }, r -> {
            assertEquals(CODE + 7, r.getPC());
            expectRegister(CX, 1);
        }, opcode, 5);
        check(r -> {
            r.setRegister(CX, 2);
            r.setFlags(fallThroughFlags);
        }, r -> {
            assertEquals(CODE + 2, r.getPC());
            expectRegister(CX, 1);
        }, opcode, 5);
    }

    private void interrupt(int vector, int flags, int... encoding) {
        check(r -> {
            r.setRegister(SP, STACK);
            r.setFlags(flags);
            r.storeWord(vector * 4, 0x1234);
            r.storeWord(vector * 4 + 2, 0x2000);
        }, r -> {
            assertEquals(0x21234, r.getPC());
            expectRegister(SP, STACK - 6);
            verifier.checkMemoryTwoBytes(STACK - 6, encoding.length);
            verifier.checkMemoryTwoBytes(STACK - 4, CODE >>> 4);
            verifier.checkMemoryTwoBytes(STACK - 2, flags | 0xf002);
            verifier.checkNotFlags(IF);
        }, encoding);
    }
}
