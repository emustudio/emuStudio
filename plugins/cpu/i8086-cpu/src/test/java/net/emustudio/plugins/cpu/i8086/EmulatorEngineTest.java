/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
    public void prefetched8088AccumulatorLoadWithSegmentOverrideMatchesTheTrace() {
        Memory memory = new Memory();
        // AAD fills the queue with MOV AL,ES:[0400h] before the load.
        memory.load(0x100, 0xd5, 0, 0x26, 0xa0, 0, 4, 0xa2, 0, 5);
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();
        long loadCycles = clock.elapsed - start;
        cpu.dispatch();

        assertEquals("MOV AL,ES:[0400h] timing from prefetched SingleStepTests A0", 12, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void cold8088AccumulatorLoadMatchesTheTrace() {
        Memory memory = new Memory();
        memory.load(0x100, 0xa0, 0, 4, 0xa2, 0, 5); // MOV AL,[0400h]; MOV [0500h],AL
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);

        cpu.dispatch();
        long loadCycles = clock.elapsed;
        cpu.dispatch();

        assertEquals("Four clocks to fetch the opcode, then 15 clocks from SingleStepTests A0", 19, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void prefetched8088AccumulatorStoreWithSegmentOverrideMatchesTheTrace() {
        Memory memory = new Memory();
        // AAD fills the queue with MOV ES:[0400h],AL before the store.
        memory.load(0x100, 0xb0, 0x31, 0xd5, 0, 0x26, 0xa2, 0, 4);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();

        assertEquals("MOV ES:[0400h],AL timing from prefetched SingleStepTests A2", 13, clock.elapsed - start);
        assertEquals(0x31, memory.read(0x400) & 0xff);
    }

    @Test
    public void prefetched8088ModRmLoadWithDirectAddressMatchesTheTrace() {
        Memory memory = new Memory();
        memory.load(0x100, 0xd5, 0, 0x26, 0x8a, 0x06, 0, 4, 0xa2, 0, 5);
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        // AAD fills the queue with the prefix, opcode, ModR/M and low displacement byte.
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();
        long loadCycles = clock.elapsed - start;
        cpu.dispatch();

        assertEquals("MOV AL,ES:[0400h] via ModR/M timing from SingleStepTests 8A", 18, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void prefetched8088MultiplyMatchesTheHardwareTrace() {
        Memory memory = new Memory();
        // AAD fills the prefetch queue and leaves AL at 21h for MUL BL.
        memory.load(0x100, 0xb8, 0x21, 0x9b, 0xbb, 0x37, 0x63, 0xd5, 0, 0xf6, 0xe3, 0xa3, 0, 4);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();
        cpu.dispatch();
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();
        long multiplyCycles = clock.elapsed - start;
        cpu.dispatch();

        assertEquals("MUL BL timing from SingleStepTests 8088 v2, F6.4 case 412", 71, multiplyCycles);
        assertEquals("Low byte of the product", 0x17, memory.read(0x400) & 0xff);
        assertEquals("High byte of the product", 0x07, memory.read(0x401) & 0xff);
    }

    @Test
    public void prefetched8088MultiplyWithMemoryOperandMatchesTheTrace() {
        Memory memory = new Memory();
        memory.load(0x100, 0xb0, 0x21, 0xd5, 0, 0xf6, 0x26, 0, 4, 0xa3, 0, 5);
        memory.load(0x400, 0x37);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();
        // AAD fills the queue with MUL byte [0400h] and leaves the first operand in AL.
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();
        long multiplyCycles = clock.elapsed - start;
        cpu.dispatch();

        assertEquals("Direct memory MUL timing from SingleStepTests 8088 v2, F6.4", 82, multiplyCycles);
        assertEquals("Low byte of the product", 0x17, memory.read(0x500) & 0xff);
        assertEquals("High byte of the product", 0x07, memory.read(0x501) & 0xff);
    }

    @Test
    public void coldShortJumpMatchesThe8088QueueRestartTrace() {
        Memory memory = new Memory();
        memory.load(0x100, 0xeb, 0x02, 0x90, 0x90, 0xf4); // JMP SHORT 0104h, with an empty queue
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);

        cpu.dispatch();

        assertEquals(0x104, cpu.address());
        assertEquals("Four clocks to fetch the opcode, then 18 clocks from SingleStepTests EB", 22, clock.elapsed);
    }

    @Test
    public void prefetchedTakenBranchMatchesThe8088QueueRestartTrace() {
        Memory memory = new Memory();
        // AAD fills the queue and clears ZF, so JNZ skips over both NOPs.
        memory.load(0x100, 0xb0, 0x01, 0xd5, 0, 0x75, 0x02, 0x90, 0x90, 0xf4);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();

        assertEquals(0x108, cpu.address());
        assertEquals("Taken JNZ timing from SingleStepTests 8088 v2, 75", 17, clock.elapsed - start);
    }

    @Test
    public void readyExtendsTheInstructionFetchBeforeMemoryIsRead() {
        List<Long> fetchTimes = new ArrayList<>();
        BusClock clock = new BusClock();
        clock.readyAt = 6;
        Memory memory = new Memory() {
            @Override public Byte read(int address) {
                if (address == 0x100) fetchTimes.add(clock.elapsed);
                return super.read(address);
            }
        };
        memory.load(0x100, 0xf4); // HLT
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);

        cpu.dispatch();

        assertEquals("T4 follows three READY wait states", List.of(7L), fetchTimes);
        assertTrue(cpu.stopped());
    }

    @Test
    public void dmaWaitsForTheCurrentFetchToFinish() {
        Memory memory = new Memory();
        memory.load(0x100, 0x90, 0xf4); // NOP; HLT
        BusClock clock = new BusClock();
        clock.requestAt = 1;
        clock.requestedCycles = 3;
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);

        cpu.dispatch();
        cpu.dispatch();

        assertEquals(List.of(4L, 5L, 6L), clock.grants);
        assertTrue(cpu.stopped());
    }

    @Test
    public void lockDefersDmaUntilTheReadModifyWriteCompletes() {
        BusClock clock = new BusClock();
        clock.requestedCycles = 1;
        Memory memory = new Memory() {
            @Override public Byte read(int address) {
                if (address == 0x400) clock.requestAt = clock.elapsed;
                return super.read(address);
            }
        };
        memory.load(0x100, 0xf0, 0xfe, 0x06, 0, 4, 0x90); // LOCK INC byte [0400h]; NOP
        memory.load(0x400, 0x41);
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(0x100);

        cpu.dispatch();
        List<Long> grantsWhileLocked = List.copyOf(clock.grants);
        cpu.dispatch();

        assertEquals(0x42, memory.read(0x400) & 0xff);
        assertTrue("No DMA grant during the locked instruction", grantsWhileLocked.isEmpty());
        assertEquals("The pending request is granted after LOCK ends", 1, clock.grants.size());
    }

    @Test
    public void nonMaskableInterruptWakesHaltWithoutEnablingMaskableInterrupts() {
        Memory memory = new Memory();
        memory.load(2 * 4, 0x00, 0x02, 0x00, 0x00);
        memory.load(0xffff0, 0xea, 0x00, 0x01, 0x00, 0x00); // Reset jumps to 0000:0100
        memory.load(0x100, 0xf4); // HLT with IF clear after reset
        EmulatorEngine cpu = new EmulatorEngine(true, memory, new Context8086.Bus() {});
        cpu.reset();
        cpu.dispatch();
        cpu.dispatch();

        cpu.requestNonMaskableInterrupt();
        boolean accepted = cpu.doInterrupt(() -> -1);

        assertTrue("NMI must be accepted even with IF clear", accepted);
        assertEquals("Address from vector 2", 0x200, cpu.address());
        assertEquals("The return address follows HLT", 1, memory.read(0xfffa) & 0xff);
        assertEquals("The return address follows HLT", 1, memory.read(0xfffb) & 0xff);
        assertFalse("The NMI edge is consumed once", cpu.doInterrupt(() -> -1));
    }

    @Test
    public void stackSegmentLoadBlocksNmiUntilTheNextInstructionSetsTheStackPointer() {
        Memory memory = new Memory();
        memory.load(2 * 4, 0x00, 0x02, 0x00, 0x00);
        memory.load(0xffff0, 0xea, 0x00, 0x01, 0x00, 0x00); // Reset jumps to 0000:0100
        memory.load(0x100, 0x8e, 0xd0, 0xbc, 0x00, 0x08); // MOV SS,AX; MOV SP,0800h
        EmulatorEngine cpu = new EmulatorEngine(false, memory, new Context8086.Bus() {});
        cpu.reset();
        cpu.dispatch();
        cpu.dispatch();

        cpu.requestNonMaskableInterrupt();
        boolean acceptedBeforeStackPointer = cpu.doInterrupt(() -> -1);
        cpu.dispatch();
        boolean acceptedAfterStackPointer = cpu.doInterrupt(() -> -1);

        assertFalse("MOV SS protects the stack pointer update", acceptedBeforeStackPointer);
        assertTrue("The NMI survives the stack segment shadow", acceptedAfterStackPointer);
        assertEquals("The return address uses the new stack", 5, memory.read(0x7fa) & 0xff);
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
        memory.load(0x10e, 0x64, 0x02); // JE alias
        memory.load(0x110, 0xc8, 0x02, 0x00); // RETF imm16 alias
        DecoderImpl decoder = new DecoderImpl(memory);

        DecodedInstruction repeated = decoder.decode(0x100);
        DecodedInstruction displaced = decoder.decode(0x103);
        DecodedInstruction test = decoder.decode(0x109);
        DecodedInstruction complement = decoder.decode(0x10c);

        assertEquals(3, repeated.length());
        assertEquals(6, displaced.length());
        assertEquals(3, test.length());
        assertEquals(2, complement.length());
        assertEquals(2, decoder.decode(0x10e).length());
        assertEquals(3, decoder.decode(0x110).length());
    }

    private static class Clock implements Context8086.Bus {
        long elapsed;
        @Override public void advance(int cycles) { elapsed += cycles; }
    }

    private static final class BusClock extends Clock {
        final List<Long> grants = new ArrayList<>();
        long readyAt;
        long requestAt = Long.MAX_VALUE;
        int requestedCycles;

        @Override public boolean isReady() { return elapsed >= readyAt; }
        @Override public boolean isBusRequested() { return elapsed >= requestAt && requestedCycles > 0; }
        @Override public void grantBusCycle() {
            grants.add(elapsed);
            requestedCycles--;
            advance(1);
        }
    }

    private static class Memory extends AbstractMemoryContext<Byte> {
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
