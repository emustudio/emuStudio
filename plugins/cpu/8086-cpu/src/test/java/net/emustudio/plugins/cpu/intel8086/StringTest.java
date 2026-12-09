/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import org.junit.Test;

public class StringTest extends InstructionsTest {
    public StringTest(String model) {
        super(model);
    }

    @Test
    public void testMOVSB() {
        moveString(false);
    }

    @Test
    public void testMOVSW() {
        moveString(true);
    }

    @Test
    public void testCMPSB() {
        compareString(false, false);
    }

    @Test
    public void testCMPSW() {
        compareString(true, false);
    }

    @Test
    public void testSCASB() {
        compareString(false, true);
    }

    @Test
    public void testSCASW() {
        compareString(true, true);
    }

    @Test
    public void testLODSB() {
        loadString(false);
    }

    @Test
    public void testLODSW() {
        loadString(true);
    }

    @Test
    public void testSTOSB() {
        storeString(false);
    }

    @Test
    public void testSTOSW() {
        storeString(true);
    }

    private void moveString(boolean word) {
        int size = word ? 2 : 1;
        check(r -> {
            r.setRegister(CX, 1);
            r.setRegister(SI, SOURCE);
            r.setRegister(DI, DESTINATION);
            r.storeWord(SOURCE, 0x1234);
            r.storeWord(DESTINATION, 0xabcd);
        }, r -> {
            expectRegister(CX, 0);
            expectRegister(SI, SOURCE + size);
            expectRegister(DI, DESTINATION + size);
            verifier.checkMemoryTwoBytes(DESTINATION, word ? 0x1234 : 0xab34);
        }, 0xf3, word ? 0xa5 : 0xa4);
    }

    private void compareString(boolean word, boolean scan) {
        int size = word ? 2 : 1;
        int opcode = (scan ? 0xae : 0xa6) + (word ? 1 : 0);
        check(r -> {
            r.setRegister(AX, 0x1234);
            r.setRegister(SI, SOURCE);
            r.setRegister(DI, DESTINATION);
            r.storeWord(SOURCE, 0x1234);
            r.storeWord(DESTINATION, 0x1234);
        }, r -> {
            expectRegister(SI, scan ? SOURCE : SOURCE + size);
            expectRegister(DI, DESTINATION + size);
            verifier.checkFlags(ZF);
            verifier.checkNotFlags(CF | OF | SF);
        }, opcode);
    }

    private void loadString(boolean word) {
        check(r -> {
            r.setRegister(AX, 0xab00);
            r.setRegister(SI, SOURCE);
            r.setFlags(DF);
            r.storeWord(SOURCE, 0x1234);
        }, r -> {
            expectRegister(AX, word ? 0x1234 : 0xab34);
            expectRegister(SI, SOURCE - (word ? 2 : 1));
        }, word ? 0xad : 0xac);
    }

    private void storeString(boolean word) {
        check(r -> {
            r.setRegister(AX, 0x1234);
            r.setRegister(DI, DESTINATION);
            r.storeWord(DESTINATION, 0xabcd);
        }, r -> {
            expectRegister(DI, DESTINATION + (word ? 2 : 1));
            verifier.checkMemoryTwoBytes(DESTINATION, word ? 0x1234 : 0xab34);
        }, word ? 0xab : 0xaa);
    }
}
