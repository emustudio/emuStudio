/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class EmulatorEngineTest {
    private static EmulatorEngine start8088(TestMemory memory, Clock clock, int address) {
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.goTo(address);
        return cpu;
    }

    private static long dispatchClocks(EmulatorEngine cpu, Clock clock) {
        long start = clock.elapsed;
        cpu.dispatch();
        return clock.elapsed - start;
    }

    @Test
    public void resetExecutesTheFarJumpAtTheTopOfTwentyBitMemory() {
        TestMemory memory = new TestMemory();
        memory.load(0xffff0, 0xea, 0x34, 0x12, 0x00, 0x02); // JMP FAR 0200:1234
        memory.load(0x3234, 0xf4); // HLT in the target firmware
        EmulatorEngine cpu = new EmulatorEngine(true, memory, new Context8086.Bus() {
        });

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
        TestMemory memory = new TestMemory();
        // AAD fills the queue before NOP and INC AX. The hardware trace starts with a full queue.
        memory.load(0x100, 0xd5, 0x0a, 0x90, 0x40, 0xa3, 0x00, 0x04); // AAD; NOP; INC AX; MOV [0400h],AX
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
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
        TestMemory memory = new TestMemory();
        memory.load(0x200, 0xd5, 0x0a, 0xa1, 0, 4, 0xa3, 0, 5); // AAD; MOV AX,[0400h]; MOV [0500h],AX
        memory.load(0x400, 0x34, 0x12);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x200);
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
        TestMemory memory = new TestMemory();
        // AAD fills the queue with MOV AL,ES:[0400h] before the load.
        memory.load(0x100, 0xd5, 0, 0x26, 0xa0, 0, 4, 0xa2, 0, 5);
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        cpu.dispatch();

        long loadCycles = dispatchClocks(cpu, clock);
        cpu.dispatch();

        assertEquals("MOV AL,ES:[0400h] timing from prefetched SingleStepTests A0", 12, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void cold8088AccumulatorLoadMatchesTheTrace() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xa0, 0, 4, 0xa2, 0, 5); // MOV AL,[0400h]; MOV [0500h],AL
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();
        long loadCycles = clock.elapsed;
        cpu.dispatch();

        assertEquals("Four clocks to fetch the opcode, then 15 clocks from SingleStepTests A0", 19, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void prefetched8088AccumulatorStoreWithSegmentOverrideMatchesTheTrace() {
        TestMemory memory = new TestMemory();
        // AAD fills the queue with MOV ES:[0400h],AL before the store.
        memory.load(0x100, 0xb0, 0x31, 0xd5, 0, 0x26, 0xa2, 0, 4);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        cpu.dispatch();
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();

        assertEquals("MOV ES:[0400h],AL timing from prefetched SingleStepTests A2", 13, clock.elapsed - start);
        assertEquals(0x31, memory.read(0x400) & 0xff);
    }

    @Test
    public void prefetched8088ModRmLoadWithDirectAddressMatchesTheTrace() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xd5, 0, 0x26, 0x8a, 0x06, 0, 4, 0xa2, 0, 5);
        memory.load(0x400, 0x31);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        // AAD fills the queue with the prefix, opcode, ModR/M and low displacement byte.
        cpu.dispatch();

        long loadCycles = dispatchClocks(cpu, clock);
        cpu.dispatch();

        assertEquals("MOV AL,ES:[0400h] via ModR/M timing from SingleStepTests 8A", 18, loadCycles);
        assertEquals(0x31, memory.read(0x500) & 0xff);
    }

    @Test
    public void prefetched8088MultiplyMatchesTheHardwareTrace() {
        TestMemory memory = new TestMemory();
        // AAD fills the prefetch queue and leaves AL at 21h for MUL BL.
        memory.load(0x100, 0xb8, 0x21, 0x9b, 0xbb, 0x37, 0x63, 0xd5, 0, 0xf6, 0xe3, 0xa3, 0, 4);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        cpu.dispatch();
        cpu.dispatch();
        cpu.dispatch();

        long multiplyCycles = dispatchClocks(cpu, clock);
        cpu.dispatch();

        assertEquals("MUL BL timing from SingleStepTests 8088 v2, F6.4 case 412", 71, multiplyCycles);
        assertEquals("Low byte of the product", 0x17, memory.read(0x400) & 0xff);
        assertEquals("High byte of the product", 0x07, memory.read(0x401) & 0xff);
    }

    @Test
    public void prefetched8088MultiplyWithMemoryOperandMatchesTheTrace() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xb0, 0x21, 0xd5, 0, 0xf6, 0x26, 0, 4, 0xa3, 0, 5);
        memory.load(0x400, 0x37);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        cpu.dispatch();
        // AAD fills the queue with MUL byte [0400h] and leaves the first operand in AL.
        cpu.dispatch();

        long multiplyCycles = dispatchClocks(cpu, clock);
        cpu.dispatch();

        assertEquals("Direct memory MUL timing from SingleStepTests 8088 v2, F6.4", 82, multiplyCycles);
        assertEquals("Low byte of the product", 0x17, memory.read(0x500) & 0xff);
        assertEquals("High byte of the product", 0x07, memory.read(0x501) & 0xff);
    }

    @Test
    public void coldShortJumpMatchesThe8088QueueRestartTrace() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xeb, 0x02, 0x90, 0x90, 0xf4); // JMP SHORT 0104h, with an empty queue
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();

        assertEquals(0x104, cpu.address());
        assertEquals("Four clocks to fetch the opcode, then 18 clocks from SingleStepTests EB", 22, clock.elapsed);
    }

    @Test
    public void prefetchedTakenBranchMatchesThe8088QueueRestartTrace() {
        TestMemory memory = new TestMemory();
        // AAD fills the queue and clears ZF, so JNZ skips over both NOPs.
        memory.load(0x100, 0xb0, 0x01, 0xd5, 0, 0x75, 0x02, 0x90, 0x90, 0xf4);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, 0x100);
        cpu.dispatch();
        cpu.dispatch();

        long start = clock.elapsed;
        cpu.dispatch();

        assertEquals(0x108, cpu.address());
        assertEquals("Taken JNZ timing from SingleStepTests 8088 v2, 75", 17, clock.elapsed - start);
    }

    @Test
    public void taken8088JcxzMatchesTheColdHardwareCapture() {
        // SingleStepTests 8088 V1, E3 case 7590, starts at 30DE:0DE0 with CX=0 and an empty queue.
        TestMemory memory = new TestMemory();
        memory.load(203712, 0xe3, 0x27, 0x90);
        memory.load(203753, 0x90);
        Clock clock = new Clock();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, clock);
        cpu.reset();
        cpu.segments[1] = 0x30de;
        cpu.goTo(203712);

        cpu.dispatch();
        cpu.clocksUntilNextInstructionByte();

        assertEquals(203753, cpu.address());
        assertEquals(0, cpu.general[1]);
        assertEquals(18, clock.elapsed - cpu.firstInstructionByteClock());
    }

    @Test
    public void prefetched8088LoopFallsThroughInFiveClocksWhenCxReachesZero() {
        TestMemory memory = new TestMemory();
        int address = 0x100;
        memory.load(address, 0xe2, 0xfe, 0x90, 0x90);
        Clock clock = new Clock();
        EmulatorEngine cpu = start8088(memory, clock, address);
        cpu.general[1] = 1;
        cpu.restorePrefetch(new byte[]{(byte) 0xe2, (byte) 0xfe, (byte) 0x90, (byte) 0x90});

        cpu.dispatch();
        cpu.clocksUntilNextInstructionByte();

        assertEquals(address + 2, cpu.address());
        assertEquals(0, cpu.general[1]);
        assertEquals(5, clock.elapsed); // Intel 8086 Family User's Manual, Table 2-21.
    }

    @Test
    public void indirectCallFetchesTheTargetBeforeWritingAnOverlappingReturnAddress() {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            TestMemory memory = new TestMemory();
            int entry = 0x100;
            int target = 0x200;
            memory.load(entry, 0xff, 0xd3); // CALL BX
            memory.load(target, 0x40, 0x90); // INC AX, NOP
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, new Clock());
            cpu.reset();
            cpu.segments[1] = 0;
            cpu.goTo(entry);
            cpu.general[3] = target;
            cpu.general[4] = target + 2; // The return address lands on the target opcode.

            cpu.dispatch();
            int callTarget = cpu.address();
            cpu.dispatch();

            String model = eightBitBus ? "8088" : "8086";
            assertEquals(model + " reaches the indirect target", target, callTarget);
            assertEquals(model + " writes the return address over the first target byte", 0x02, memory.read(target) & 0xff);
            assertEquals(model + " executes the already prefetched INC", 1, cpu.general[0]);
        }
    }

    @Test
    public void loadingCsLetsTheCurrentFetchFinishInTheOldSegment() {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            TestMemory memory = new TestMemory();
            memory.load(0x102, 0x43, 0x90); // INC BX, NOP in the old segment
            memory.load(0x2102, 0xf4, 0x41, 0x41); // HLT, INC CX, INC CX in the new segment
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, new Clock());
            cpu.reset();
            cpu.segments[1] = 0;
            cpu.goTo(0x100);
            cpu.general[0] = 0x200;
            cpu.restorePrefetch(new byte[]{(byte) 0x8e, (byte) 0xc8}); // MOV CS, AX

            cpu.dispatch();
            assertEquals(0x2102, cpu.address());
            cpu.dispatch();
            assertEquals(1, cpu.general[3]);
            cpu.dispatch();
            if (!eightBitBus) cpu.dispatch();
            assertEquals(1, cpu.general[1]);
        }
    }

    @Test
    public void readyExtendsTheInstructionFetchBeforeMemoryIsRead() {
        List<Long> fetchTimes = new ArrayList<>();
        BusClock clock = new BusClock();
        clock.readyAt = 6;
        TestMemory memory = new TestMemory() {
            @Override
            public Byte read(int address) {
                if (address == 0x100) fetchTimes.add(clock.elapsed);
                return super.read(address);
            }
        };
        memory.load(0x100, 0xf4); // HLT
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();

        assertEquals("Data is sampled after three READY wait states, before T4", List.of(6L), fetchTimes);
        assertTrue(cpu.stopped());
    }

    @Test
    public void wordInputSamplesEachTransferAfterReadyAndBeforeT4() {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            for (int port : new int[]{0x80, 0x81}) {
                List<Long> sampleClocks = new ArrayList<>();
                Clock clock = new Clock() {
                    @Override
                    public boolean isReady() {
                        return elapsed >= 9;
                    }

                    @Override
                    public int readPort(int address) {
                        sampleClocks.add(elapsed);
                        return address == port ? 0x34 : 0x12;
                    }
                };
                EmulatorEngine cpu = new EmulatorEngine(eightBitBus, new TestMemory(), clock);
                cpu.reset();
                byte[] queue = new byte[eightBitBus ? 4 : 6];
                queue[0] = (byte) 0xed; // IN AX, DX
                cpu.restorePrefetch(queue);
                cpu.general[2] = port;

                cpu.dispatch();

                boolean split = eightBitBus || (port & 1) != 0;
                assertEquals(split ? List.of(9L, 13L) : List.of(9L, 9L), sampleClocks);
                assertEquals(split ? 14 : 10, clock.elapsed);
                assertEquals(0x1234, cpu.general[0]);
            }
        }
    }

    @Test
    public void dmaWaitsForTheCurrentFetchToFinish() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0x90, 0xf4); // NOP; HLT
        BusClock clock = new BusClock();
        clock.requestAt = 1;
        clock.requestedCycles = 3;
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();
        cpu.dispatch();

        assertEquals(List.of(4L, 5L, 6L), clock.grants);
        assertTrue(cpu.stopped());
    }

    @Test
    public void lockDefersDmaUntilTheReadModifyWriteCompletes() {
        BusClock clock = new BusClock();
        clock.requestedCycles = 1;
        TestMemory memory = new TestMemory() {
            @Override
            public Byte read(int address) {
                if (address == 0x400) clock.requestAt = clock.elapsed;
                return super.read(address);
            }
        };
        memory.load(0x100, 0xf0, 0xfe, 0x06, 0, 4, 0x90); // LOCK INC byte [0400h]; NOP
        memory.load(0x400, 0x41);
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();
        List<Long> grantsWhileLocked = List.copyOf(clock.grants);
        cpu.dispatch();

        assertEquals(0x42, memory.read(0x400) & 0xff);
        assertTrue("No DMA grant during the locked instruction", grantsWhileLocked.isEmpty());
        assertEquals("The pending request is granted after LOCK ends", 1, clock.grants.size());
    }

    @Test
    public void fixedIoWaitStateDelaysEachByteOfAn8088WordTransfer() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xe7, 0x40, 0xe5, 0x40); // OUT 40h,AX; IN AX,40h
        List<Long> writes = new ArrayList<>();
        List<Long> reads = new ArrayList<>();
        Clock clock = new Clock() {
            @Override
            public int ioWaitStates() {
                return 1;
            }

            @Override
            public void writePort(int port, int value) {
                writes.add(elapsed);
            }

            @Override
            public int readPort(int port) {
                reads.add(elapsed);
                return 0xff;
            }
        };
        EmulatorEngine cpu = start8088(memory, clock, 0x100);

        cpu.dispatch();
        cpu.dispatch();

        assertEquals(2, writes.size());
        assertEquals(2, reads.size());
        // Both bytes are sampled before their respective T4, one transfer apart.
        assertEquals(5, writes.get(1) - writes.get(0));
        assertEquals(5, reads.get(1) - reads.get(0));
    }

    @Test
    public void memoryWaitStatesAreAddedToEachByteOfAn8088WordTransfer() {
        List<Integer> addresses = new ArrayList<>();
        int[] elapsed = new int[2];
        for (int waitStates = 0; waitStates < 2; waitStates++) {
            int delay = waitStates;
            addresses.clear();
            TestMemory memory = new TestMemory();
            memory.load(0x100, 0xa3, 0xff, 0x04); // MOV [04FFh],AX
            Clock clock = new Clock() {
                @Override
                public int memoryWaitStates(int address) {
                    addresses.add(address);
                    return address == 0x500 ? 6 * delay : 0;
                }
            };
            EmulatorEngine cpu = start8088(memory, clock, 0x100);
            cpu.dispatch();
            elapsed[waitStates] = cpu.elapsed();
        }

        assertEquals(List.of(0x4ff, 0x500), addresses);
        assertEquals(6, elapsed[1] - elapsed[0]);
    }

    @Test
    public void resetRomReadsIoAndServicesAnExternalInterruptOnBothModels() {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            String model = eightBitBus ? "8088" : "8086";
            TestMemory memory = new TestMemory();
            memory.load(0xffff0, 0xea, 0x00, 0x01, 0x00, 0x00); // JMP 0000:0100
            memory.load(0x100, 0xe4, 0x80, 0xa2, 0x00, 0x04, 0xfb, 0xf4); // IN; save AL to RAM; STI; HLT
            memory.load(0x200, 0xb0, 0x55, 0xe6, 0x81, 0xcf); // MOV AL,55h; OUT 81h,AL; IRET
            memory.load(8 * 4, 0x00, 0x02, 0x00, 0x00);
            List<Integer> writes = new ArrayList<>();
            Context8086.Bus bus = new Context8086.Bus() {
                @Override
                public int readPort(int port) {
                    return port == 0x80 ? 0x42 : 0xff;
                }

                @Override
                public void writePort(int port, int value) {
                    writes.add(port << 8 | value);
                }

                @Override
                public int acknowledgeInterrupt() {
                    return 8;
                }
            };
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, bus);
            cpu.reset();
            assertEquals(model + " reset vector", 0xffff0, cpu.address());
            cpu.dispatch(); // Reset jump
            cpu.dispatch(); // IN
            cpu.dispatch(); // Save to RAM
            cpu.dispatch(); // STI

            boolean acceptedDuringStiShadow = cpu.doInterrupt(() -> -1);
            cpu.dispatch(); // HLT
            boolean acceptedAfterHalt = cpu.doInterrupt(() -> -1);
            int handlerAddress = cpu.address();
            cpu.dispatch(); // MOV
            cpu.dispatch(); // OUT
            cpu.dispatch(); // IRET

            assertEquals(model + " stores the port byte in RAM", 0x42, memory.read(0x400) & 0xff);
            assertFalse(model + " defers IRQ until after the instruction following STI", acceptedDuringStiShadow);
            assertTrue(model + " accepts IRQ after HLT", acceptedAfterHalt);
            assertEquals(model + " enters the external interrupt handler", 0x200, handlerAddress);
            assertEquals(model + " writes the handler's port byte", List.of(0x8155), writes);
            assertEquals(model + " resumes after HLT", 0x107, cpu.address());
        }
    }

    @Test
    public void nonMaskableInterruptWakesHaltWithoutEnablingMaskableInterrupts() {
        TestMemory memory = new TestMemory();
        memory.load(2 * 4, 0x00, 0x02, 0x00, 0x00);
        memory.load(0xffff0, 0xea, 0x00, 0x01, 0x00, 0x00); // Reset jumps to 0000:0100
        memory.load(0x100, 0xf4); // HLT with IF clear after reset
        EmulatorEngine cpu = new EmulatorEngine(true, memory, new Context8086.Bus() {
        });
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
    public void waitAdvancesTheBusAndIsRestartedAfterNmi() {
        TestMemory memory = new TestMemory();
        memory.load(2 * 4, 0x00, 0x02, 0x00, 0x00);
        memory.load(0x100, 0x9b, 0x40); // WAIT; INC AX
        memory.load(0x200, 0xcf); // IRET
        class BusyBus implements Context8086.Bus {
            boolean busy = true;
            int elapsed;

            @Override
            public boolean isTestActive() {
                return busy;
            }

            @Override
            public void advance(int clocks) {
                elapsed += clocks;
            }
        }
        BusyBus bus = new BusyBus();
        EmulatorEngine cpu = new EmulatorEngine(true, memory, bus);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.dispatch();
        assertEquals(0x100, cpu.address());
        int before = bus.elapsed;
        cpu.dispatch();
        assertEquals(5, bus.elapsed - before);
        assertEquals(0, cpu.general[0]);

        cpu.requestNonMaskableInterrupt();
        assertTrue(cpu.doInterrupt(() -> -1));
        assertEquals(0x200, cpu.address());
        bus.busy = false;
        cpu.dispatch(); // IRET
        assertEquals(0x100, cpu.address());
        cpu.dispatch(); // WAIT
        assertEquals(0x101, cpu.address());
        cpu.dispatch(); // INC AX
        assertEquals(1, cpu.general[0]);
    }

    @Test
    public void escapeSendsRegisterEncodingAndSegmentOverriddenMemoryOperand() {
        TestMemory memory = new TestMemory();
        memory.load(0x100, 0xd9, 0xe8, 0x26, 0xdd, 0x46, 0x04); // FLD1; FLD ES:[BP+4]
        memory.load(0x234, 0x78, 0x56);
        List<List<Integer>> escapes = new ArrayList<>();
        Context8086.Bus bus = new Context8086.Bus() {
            @Override
            public void escape(int opcode, int modRm, int ip, int operand, int word) {
                escapes.add(List.of(opcode, modRm, ip, operand, word));
            }
        };
        EmulatorEngine cpu = new EmulatorEngine(true, memory, bus);
        cpu.reset();
        cpu.goTo(0x100);
        cpu.segments[0] = 0x20;
        cpu.general[5] = 0x30;
        cpu.dispatch();
        cpu.dispatch();
        assertEquals(List.of(List.of(0xd9, 0xe8, 0x100, -1, 0),
                List.of(0xdd, 0x46, 0x103, 0x234, 0x5678)), escapes);
    }

    @Test
    public void stackSegmentLoadBlocksNmiUntilTheNextInstructionSetsTheStackPointer() {
        TestMemory memory = new TestMemory();
        memory.load(2 * 4, 0x00, 0x02, 0x00, 0x00);
        memory.load(0xffff0, 0xea, 0x00, 0x01, 0x00, 0x00); // Reset jumps to 0000:0100
        memory.load(0x100, 0x8e, 0xd0, 0xbc, 0x00, 0x08); // MOV SS,AX; MOV SP,0800h
        EmulatorEngine cpu = new EmulatorEngine(false, memory, new Context8086.Bus() {
        });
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
            TestMemory memory = new TestMemory();
            // The segment and offset put the low byte at FFFFFh and the high byte at 00000h.
            memory.load(0x200, 0xb8, 0xff, 0xff, 0x8e, 0xd8, 0xa1, 0x0f, 0x00, 0x26, 0xa3, 0x00, 0x04);
            memory.load(0xfffff, 0x78);
            memory.load(0, 0x56);
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, new Context8086.Bus() {
            });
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
    public void decoderRendersPrefixesDisplacementsAndGroups() throws Exception {
        TestMemory memory = new TestMemory();
        DecoderImpl decoder = new DecoderImpl(memory);
        assertDecoded(decoder, memory, "REP MOVSW", 0x2e, 0xf3, 0xa5);
        assertDecoded(decoder, memory, "ES: ADD [BX+SI], AL", 0xf0, 0x26, 0x00, 0x00);
        assertDecoded(decoder, memory, "LOCK XCHG [BX], AL", 0xf0, 0x86, 0x07);
        assertDecoded(decoder, memory, "MOV WORD PTR [BP+80h], 1234h", 0xc7, 0x86, 0x80, 0, 0x34, 0x12);
        assertDecoded(decoder, memory, "MOV CX, [BP-2h]", 0x8b, 0x4e, 0xfe);
        assertDecoded(decoder, memory, "DS: MOV [1234h], DL", 0x3e, 0x88, 0x16, 0x34, 0x12);
        assertDecoded(decoder, memory, "SUB SP, BX", 0x29, 0xdc);
        assertDecoded(decoder, memory, "CMP WORD PTR [DI+7h], -2h", 0x83, 0x7d, 0x07, 0xfe);
        assertDecoded(decoder, memory, "TEST AL, 33h", 0xf6, 0xc0, 0x33);
        assertDecoded(decoder, memory, "NOT AL", 0xf6, 0xd0);
        assertDecoded(decoder, memory, "SHL BYTE PTR [SI], CL", 0xd2, 0x24);
        assertDecoded(decoder, memory, "SETMO AX, 1", 0xd1, 0xf0);
        assertDecoded(decoder, memory, "SETMOC AL, CL", 0xd2, 0xf0);
        assertDecoded(decoder, memory, "SETMOC WORD PTR [BX+SI], CL", 0xd3, 0x30);
        assertDecoded(decoder, memory, "MOV ES, AX", 0x8e, 0xc0);
        assertDecoded(decoder, memory, "PUSH [BX]", 0xff, 0x37);
        assertDecoded(decoder, memory, "ESC 08h, [BP+SI]", 0xd9, 0x02);
        assertDecoded(decoder, memory, "JE -3h", 0x64, 0xfd);
        assertDecoded(decoder, memory, "CALL F000h:FFF0h", 0x9a, 0xf0, 0xff, 0x00, 0xf0);
        assertDecoded(decoder, memory, "RETF 2h", 0xc8, 0x02, 0x00);
        assertDecoded(decoder, memory, "POP CS", 0x0f);
    }

    private static void assertDecoded(DecoderImpl decoder, TestMemory memory, String mnemonic, int... encoding)
            throws Exception {
        memory.load(0x100, encoding);
        DecodedInstruction instruction = decoder.decode(0x100);
        assertEquals(mnemonic, instruction.getText());
        assertEquals(mnemonic, encoding.length, instruction.getLength());
    }

    private static class Clock implements Context8086.Bus {
        long elapsed;

        @Override
        public void advance(int cycles) {
            elapsed += cycles;
        }
    }

    private static final class BusClock extends Clock {
        final List<Long> grants = new ArrayList<>();
        long readyAt;
        long requestAt = Long.MAX_VALUE;
        int requestedCycles;

        @Override
        public boolean isReady() {
            return elapsed >= readyAt;
        }

        @Override
        public boolean isBusRequested() {
            return elapsed >= requestAt && requestedCycles > 0;
        }

        @Override
        public void grantBusCycle() {
            grants.add(elapsed);
            requestedCycles--;
            advance(1);
        }
    }
}
