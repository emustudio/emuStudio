/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class EmulatorEngineTest {
    @Test
    public void resetExecutesTheFarJumpAtTheTopOfTwentyBitMemory() {
        Memory memory = new Memory();
        memory.load(0xffff0, 0xea, 0x34, 0x12, 0x00, 0x02); // JMP FAR 0200:1234
        memory.load(0x3234, 0xf4); // HLT in the target firmware
        EmulatorEngine cpu = new EmulatorEngine(true, memory, new Context8086.Bus() {});

        cpu.reset();
        int resetAddress = cpu.address();
        cpu.dispatch();
        int firmwareAddress = cpu.address();
        cpu.dispatch();

        assertEquals(0xffff0, resetAddress);
        assertEquals(0x3234, firmwareAddress);
        assertTrue(cpu.stopped());
    }

    @Test
    public void prefetched8088NopAndIncrementUseHardwareClockCounts() {
        Memory memory = new Memory();
        // AAD fills the queue before NOP and INC AX. The hardware trace starts with a full queue.
        memory.load(0x100, 0xd5, 0x0a, 0x90, 0x40, 0xa3, 0x00, 0x04); // AAD; NOP; INC AX; MOV [0400h],AX
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();

        long beforeNop = clock.elapsed;
        cpu.dispatch();
        long afterNop = clock.elapsed;
        cpu.dispatch();
        long afterIncrement = clock.elapsed;
        cpu.dispatch();

        assertEquals("NOP clock count", 3, afterNop - beforeNop);
        assertEquals("INC AX clock count", 2, afterIncrement - afterNop);
        assertEquals("INC result stored by the guest", 1, memory.read(0x400) & 0xff);
    }

    @Test
    public void prefetched8088WordReadUsesTwoByteTransfers() {
        Memory memory = new Memory();
        memory.load(0x200, 0xd5, 0x0a, 0xa1, 0, 4, 0xa3, 0, 5); // AAD; MOV AX,[0400h]; MOV [0500h],AX
        memory.load(0x400, 0x34, 0x12);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x200);
        cpu.dispatch();

        long beforeRead = clock.elapsed;
        cpu.dispatch();
        long afterRead = clock.elapsed;
        cpu.dispatch();

        assertEquals("MOV AX,[0400h] clock count", 14, afterRead - beforeRead);
        assertEquals("MOV reads the little-endian word", 0x34, memory.read(0x500) & 0xff);
        assertEquals(0x12, memory.read(0x501) & 0xff);
    }

    @Test
    public void wordReadWrapsTwentyBitPhysicalAddressOnBothModels() {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            Memory memory = new Memory();
            // The segment and offset put the low byte at FFFFFh and the high byte at 00000h.
            memory.load(0x200, 0xb8, 0xff, 0xff, 0x8e, 0xd8, 0xa1, 0x0f, 0x00, 0x26, 0xa3, 0x00, 0x04);
            memory.load(0xfffff, 0x78);
            memory.load(0, 0x56);
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, new Context8086.Bus() {});
            cpu.reset();
            cpu.goTo(0x200);
            cpu.dispatch();
            cpu.dispatch();

            cpu.dispatch();
            cpu.dispatch(); // Store AX through ES, which remains zero.

            String model = eightBitBus ? "8088" : "8086";
            assertEquals(model + " low byte", 0x78, memory.read(0x400) & 0xff);
            assertEquals(model + " high byte", 0x56, memory.read(0x401) & 0xff);
        }
    }

    @Test
    public void edigenRecognizesPrefixesDisplacementsAndGroupImmediates() throws Exception {
        Memory memory = new Memory();
        memory.load(0x100, 0x2e, 0xf3, 0xa5); // REP CS:MOVSW
        memory.load(0x103, 0xc7, 0x86, 0x80, 0, 0x34, 0x12); // MOV [BP+80h],1234h
        memory.load(0x109, 0xf6, 0xc0, 0x33); // TEST AL,33h
        memory.load(0x10c, 0xf6, 0xd0); // NOT AL (same opcode group, no immediate)
        DecoderImpl decoder = new DecoderImpl(memory);

        DecodedInstruction repeated = decoder.decode(0x100);
        DecodedInstruction displaced = decoder.decode(0x103);
        DecodedInstruction test = decoder.decode(0x109);
        DecodedInstruction complement = decoder.decode(0x10c);

        assertEquals(3, repeated.length());
        assertEquals(6, displaced.length());
        assertEquals(3, test.length());
        assertEquals(2, complement.length());
    }

    private static final class Clock implements Context8086.Bus {
        long elapsed;
        @Override public void advance(int cycles) { elapsed += cycles; }
    }

    private static final class Memory extends AbstractMemoryContext<Byte> {
        private final byte[] data = new byte[1 << 20];

        void load(int address, int... values) {
            for (int i = 0; i < values.length; i++) data[address + i] = (byte) values[i];
        }

        @Override public Byte read(int address) { return data[address]; }
        @Override public Byte[] read(int address, int count) {
            Byte[] result = new Byte[count];
            for (int i = 0; i < count; i++) result[i] = data[address + i];
            return result;
        }
        @Override public void write(int address, Byte value) { data[address] = value; }
        @Override public void write(int address, Byte[] values, int count) {
            for (int i = 0; i < count; i++) write(address + i, values[i]);
        }
        @Override public Class<Byte> getCellTypeClass() { return Byte.class; }
        @Override public int getSize() { return data.length; }
        @Override public void clear() { Arrays.fill(data, (byte) 0); }
    }
}
