/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Checks what is on the address bus in each cycle. Expected cycles are in the notation of
 * <a href="https://worldofspectrum.org/faq/reference/48kreference.htm">ZX Spectrum documentation</a>: reads and writes are
 * {@code address:3} (or {@code :4} for opcodes), internal cycles are {@code address:1xn}.
 */
public class BusCyclesTest {
    private static final int PROGRAM = 0x8000;

    private final CpuFixture fixture = new CpuFixture();
    private final EmulatorEngine engine = fixture.cpu.getEngine();
    private final List<String> bus = new ArrayList<>();
    private int busCycles;
    private int opcodes;

    public BusCyclesTest() throws Exception {
    }

    @Before
    public void setUp() {
        fixture.memory.setMemory(new byte[0x10000]);
        RecordingMemory recordingMemory = new RecordingMemory();
        engine.setMemory(recordingMemory);
        for (int port = 0; port < 256; port++) {
            fixture.context.attachDevice(port, new RecordingPort());
        }
        fixture.context.setInternalCyclesListener((address, cycles) -> record(address, "1x" + cycles, cycles));
    }

    @After
    public void tearDown() {
        fixture.cpu.destroy();
    }

    @Test
    public void testEveryCycleOfEveryInstructionIsOnTheBus() throws Exception {
        List<String> wrong = new ArrayList<>();
        int[][] prefixes = {
                {}, {0xCB}, {0xED}, {0xDD}, {0xFD}, {0xDD, 0xED}, {0xFD, 0xDD}, {0xDD, 0xCB, 5}, {0xFD, 0xCB, 5}
        };
        for (int[] prefix : prefixes) {
            for (int opcode = 0; opcode < 256; opcode++) {
                for (int flags : new int[]{0, 0xFF}) {
                    for (int b : new int[]{1, 2}) {
                        int[] program = IntStream.concat(IntStream.of(prefix), IntStream.of(opcode, 0x10, 0x20)).toArray();
                        prepare(program);
                        opcodes = opcodeFetches(program);
                        engine.regs[REG_B] = b;
                        engine.flags = flags;
                        int cycles = engine.step();
                        if (cycles != busCycles) {
                            wrong.add(IntStream.of(program).mapToObj(value -> Numbers.formatHex(value, 8))
                                    .collect(Collectors.joining(" ")) + ": " + cycles + " cycles, bus: " + bus);
                        }
                    }
                }
            }
        }
        assertTrue(String.join("\n", wrong), wrong.isEmpty());
    }

    @Test
    public void testInternalCyclesOfRegisterInstructions() throws Exception {
        assertBus("8000:4 3F7F:1x2", 0x03); // INC BC
        assertBus("8000:4 3F7F:1x7", 0x09); // ADD HL,BC
        assertBus("8000:4 8001:4 3F00:1x7", 0xED, 0x4A); // ADC HL,BC
        assertBus("8000:4 8001:4 3F00:1x7", 0xDD, 0x09); // ADD IX,BC
        assertBus("8000:4 8001:4 3F00:1x1", 0xED, 0x47); // LD I,A
        assertBus("8000:4 8001:4 3F00:1x1", 0xED, 0x4F); // LD R,A
        assertBus("8000:4 3F7F:1x2", 0xF9); // LD SP,HL
    }

    @Test
    public void testInternalCyclesOfMemoryInstructions() throws Exception {
        assertBus("8000:4 7000:3 7000:1x1 7000:3", 0x34); // INC (HL)
        assertBus("8000:4 8001:4 7000:3 7000:1x1 7000:3", 0xCB, 0x06); // RLC (HL)
        assertBus("8000:4 8001:4 7000:3 7000:1x1", 0xCB, 0x46); // BIT 0,(HL)
        assertBus("8000:4 8001:4 7000:3 7000:1x4 7000:3", 0xED, 0x67); // RRD
        assertBus("8000:4 8001:4 8002:3 8002:1x5 5005:3", 0xDD, 0x7E, 5); // LD A,(IX+5)
        assertBus("8000:4 8001:4 8002:3 8003:3 8003:1x2 5005:3", 0xDD, 0x36, 5, 1); // LD (IX+5),1
        assertBus("8000:4 8001:4 8002:3 8002:1x5 5005:3 5005:1x1 5005:3", 0xDD, 0x34, 5); // INC (IX+5)
        assertBus("8000:4 8001:4 8002:3 8003:3 8003:1x2 5005:3 5005:1x1 5005:3", 0xDD, 0xCB, 5, 6); // RLC (IX+5)
        assertBus("8000:4 8001:4 8002:3 8003:3 8003:1x2 5005:3 5005:1x1", 0xDD, 0xCB, 5, 0x46); // BIT 0,(IX+5)
    }

    @Test
    public void testInternalCyclesOfStackAndJumps() throws Exception {
        assertBus("8000:4 3F7F:1x1 BFFF:3 BFFE:3", 0xC5); // PUSH BC
        assertBus("8000:4 3F7F:1x1 BFFF:3 BFFE:3", 0xC7); // RST 0
        assertBus("8000:4 3F7F:1x1 C000:3 C001:3", 0xC0); // RET NZ
        assertBus("8000:4 8001:3 8002:3 8002:1x1 BFFF:3 BFFE:3", 0xCD, 0, 0x90); // CALL
        assertBus("8000:4 C000:3 C001:3 C001:1x1 C001:3 C000:3 C000:1x2", 0xE3); // EX (SP),HL
        assertBus("8000:4 8001:3 8001:1x5", 0x18, 5); // JR
        assertBus("8000:4 3F7F:1x1 8001:3 8001:1x5", 0x10, 5); // DJNZ
    }

    @Test
    public void testInternalCyclesOfBlockInstructions() throws Exception {
        assertBus("8000:4 8001:4 7000:3 6000:3 6000:1x2 6000:1x5", 0xED, 0xB0); // LDIR
        assertBus("8000:4 8001:4 7000:3 6000:3 6000:1x2", 0xED, 0xA8); // LDD
        assertBus("8000:4 8001:4 7000:3 7000:1x5 7000:1x5", 0xED, 0xB9); // CPDR
        assertBus("8000:4 8001:4 3F00:1x1 02FE:IO 7000:3 7000:1x5", 0xED, 0xB2); // INIR
        assertBus("8000:4 8001:4 3F00:1x1 7000:3 01FE:IO 01FE:1x5", 0xED, 0xBB); // OTDR
    }

    @Test
    public void testInterruptIsAcknowledgedBeforeReturnAddressIsPushed() throws Exception {
        prepare(0);
        engine.IFF[0] = true;
        engine.interruptMode = 1;
        fixture.context.signalInterrupt(new byte[0]);

        opcodes = 0;
        assertEquals(13, engine.step());
        assertEquals("8000:1x7 BFFF:3 BFFE:3", String.join(" ", bus));
    }

    @Test
    public void testHaltedCpuFetchesTheOpcodeAfterHalt() throws Exception {
        prepare(0x76, 0x3C); // HALT; INC A
        engine.IFF[0] = true;
        engine.interruptMode = 1;
        engine.step();
        opcodes = 1;
        assertEquals(4, engine.step());
        assertEquals(PROGRAM, engine.PC);
        assertEquals(0, engine.regs[REG_A]);

        fixture.context.signalInterrupt(new byte[0]);
        engine.step();
        assertEquals("8000:4 8001:4 8001:1x7 BFFF:3 BFFE:3", String.join(" ", bus));
        assertEquals(PROGRAM + 1, fixture.readWord(0xBFFE));
    }

    @Test
    public void testMemoryIsRefreshedInEachOpcodeFetch() throws Exception {
        List<String> refreshes = new ArrayList<>();
        fixture.context.setInternalCyclesListener(new ContextZ80.InternalCyclesListener() {
            @Override
            public void internalCycles(int address, int cycles) {
            }

            @Override
            public void refreshed(int address) {
                refreshes.add(String.format("%04X after %d", address, bus.size()));
            }
        });
        prepare(0xDD, 0xCB, 5, 6); // RLC (IX+5)
        engine.IFF[0] = true;
        engine.interruptMode = 1;
        engine.step();
        fixture.context.signalInterrupt(new byte[0]);
        engine.step();

        assertEquals(List.of("3F7F after 1", "3F00 after 2", "3F01 after 6"), refreshes);
    }

    private void assertBus(String expected, int... program) throws Exception {
        prepare(program);
        opcodes = opcodeFetches(program);
        engine.regs[REG_A] = 0x55;
        engine.regs[REG_B] = 2;
        engine.step();
        assertEquals(expected, String.join(" ", bus));
    }

    private static int opcodeFetches(int[] program) {
        int count = 0;
        while (program[count] == 0xDD || program[count] == 0xFD) {
            count++;
        }
        if (program[count] == 0xED || program[count] == 0xCB && count == 0) {
            count++;
        }
        return count + 1;
    }

    private void prepare(int... program) {
        fixture.setProgram(PROGRAM, program);
        engine.reset(PROGRAM);
        engine.I = 0x3F;
        engine.R = 0x7E;
        engine.SP = 0xC000;
        engine.IX = engine.IY = 0x5000;
        engine.regs[REG_C] = 0xFE;
        engine.regs[REG_D] = 0x60;
        engine.regs[REG_H] = 0x70;
        bus.clear();
        busCycles = 0;
        opcodes = 1;
    }

    private void record(int address, String cycles, int count) {
        bus.add(String.format("%04X:%s", address, cycles));
        busCycles += count;
    }

    private void recordMemory(int address) {
        int cycles = opcodes-- > 0 ? 4 : 3;
        record(address, String.valueOf(cycles), cycles);
    }

    private final class RecordingMemory extends ByteMemoryStub {
        RecordingMemory() {
            super(Numbers.Strategy.LITTLE_ENDIAN);
        }

        @Override
        public Byte read(int address) {
            recordMemory(address);
            return fixture.memory.read(address);
        }

        @Override
        public void write(int address, Byte value) {
            recordMemory(address);
            fixture.memory.write(address, value);
        }
    }

    private final class RecordingPort extends FakeByteDevice {
        @Override
        public Byte read(int address) {
            record(address, "IO", 4);
            return super.read(address);
        }

        @Override
        public void write(int address, Byte value) {
            record(address, "IO", 4);
        }
    }
}
