/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.number.Numbers;

class TestMemory extends ByteMemoryStub {
    TestMemory() {
        super(Numbers.Strategy.LITTLE_ENDIAN);
        setMemory(new byte[EmulatorEngine.ADDRESS_MASK + 1]);
    }

    void load(int address, int... bytes) {
        for (int i = 0; i < bytes.length; i++) {
            write(address + i, (byte) bytes[i]);
        }
    }
}
