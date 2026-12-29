/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.REG_A;
import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.REG_D;
import static org.junit.Assert.*;

public class CpuImplTest {
    private static final int NOP = 0x00;
    private static final int EI = 0xFB;
    private static final int HALT = 0x76;
    private static final int JP = 0xC3;
    private static final int LD_SP = 0x31;
    private static final int PREFIX_ED = 0xED;
    private static final int IM_1 = 0x56;
    private static final int IM_2 = 0x5E;
    private static final int LD_A_I = 0x57;
    private static final int LD_A_R = 0x5F;
    private static final int RST_38 = 0xFF;
    private static final int STACK = 0x1000;

    private final CpuFixture fixture = new CpuFixture();
    private final CpuImpl cpu = fixture.cpu;
    private final EmulatorEngine engine = cpu.getEngine();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public CpuImplTest() throws Exception {
    }

    @After
    public void tearDown() {
        cpu.pause();
        executor.shutdownNow();
        cpu.destroy();
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(cpu.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testDecoderOfTheContextDisassemblesTheMemory() throws Exception {
        fixture.setProgram(0, LD_SP, 0x34, 0x12);

        assertEquals("ld sp, 1234h", fixture.context.getDecoder().decode(0).getText());
    }

    @Test
    public void testInterruptIsAcceptedAsAStepOfItsOwn() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        fixture.setProgram(0x38, NOP);
        cpu.reset(0);
        cpu.step();
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) RST_38});

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step()); // EI enables interrupts after the next instruction
        assertEquals(5, engine.PC);

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(0x38, engine.PC);
        assertFalse(engine.IFF[0]);
        assertFalse(engine.IFF[1]);
        assertEquals(STACK - 2, engine.SP);
        assertEquals(5, fixture.readWord(STACK - 2));

        cpu.step();
        assertEquals(0x39, engine.PC);
    }

    @Test
    public void testRepeatedEiPostponesInterrupt() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, EI, NOP, NOP);
        resetAndStep(2);
        fixture.context.signalInterrupt(new byte[]{(byte) RST_38});

        cpu.step();
        assertEquals(5, engine.PC);
        cpu.step();
        assertEquals(6, engine.PC);
        cpu.step();
        assertEquals(0x38, engine.PC);
    }

    @Test
    public void testOnlyLastPrefixOfLongSequenceIsEffective() throws Exception {
        int prefixes = 20000;
        for (int i = 0; i < prefixes; i++) {
            fixture.setProgram(i, i % 2 == 0 ? 0xDD : 0xFD);
        }
        fixture.setProgram(prefixes, 0x21, 0x34, 0x12); // LD IY, 1234h
        cpu.reset(0);

        assertEquals((prefixes - 1) * 4 + 14, engine.step());
        assertEquals(0, engine.IX);
        assertEquals(0x1234, engine.IY);
        assertEquals(prefixes + 3, engine.PC);
    }

    @Test
    public void testMemoryFullOfPrefixesDoesNotBlockTheCpu() throws Exception {
        int[] prefixes = new int[0x10000];
        Arrays.fill(prefixes, 0xDD);
        fixture.setProgram(0, prefixes);
        cpu.reset(0);

        assertTrue(engine.step() > 0);
    }

    @Test
    public void testInterruptInMode0CanCallAnAddress() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        resetAndStep(3);
        fixture.context.signalInterrupt(new byte[]{(byte) 0xCD, 0x34, 0x02});
        cpu.step();

        assertEquals(0x234, engine.PC);
        assertEquals(5, fixture.readWord(STACK - 2));
    }

    @Test
    public void testInterruptInMode1CallsAddress38h() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, PREFIX_ED, IM_1, EI, NOP, NOP);
        resetAndStep(4);
        fixture.context.signalInterrupt(new byte[]{NOP});
        cpu.step();

        assertEquals(0x38, engine.PC);
        assertEquals(7, fixture.readWord(STACK - 2));
    }

    @Test
    public void testInterruptInMode2JumpsThroughTheVectorTable() {
        // LD A,20h; LD I,A; IM 2
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, 0x3E, 0x20, PREFIX_ED, 0x47, PREFIX_ED, IM_2, EI, NOP,
                NOP);
        fixture.setProgram(0x2010, 0x00, 0x03);
        resetAndStep(6);
        fixture.context.signalInterrupt(new byte[]{0x10});
        cpu.step();

        assertEquals(0x300, engine.PC);
        assertEquals(11, fixture.readWord(STACK - 2));
    }

    @Test
    public void testInterruptIsLostIfInterruptsAreDisabled() {
        fixture.setProgram(0, NOP, EI, NOP, NOP);
        cpu.reset(0);
        fixture.context.signalInterrupt(new byte[]{(byte) RST_38});
        for (int i = 0; i < 4; i++) {
            cpu.step();
        }

        assertEquals(4, engine.PC);
        assertTrue(engine.IFF[0]);
    }

    @Test
    public void testCancelledInterruptIsNotAccepted() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP, NOP);
        resetAndStep(3);
        fixture.context.signalInterrupt(new byte[]{(byte) RST_38});
        fixture.context.cancelInterrupt();
        cpu.step();
        assertEquals(6, engine.PC);

        fixture.context.signalNonMaskableInterrupt();
        fixture.context.cancelInterrupt();
        cpu.step();
        assertEquals("NMI cannot be cancelled", 0x66, engine.PC);
    }

    @Test
    public void testInterruptAfterReadOfIff2ClearsParity() {
        for (int opcode : new int[]{LD_A_I, LD_A_R}) {
            fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, PREFIX_ED, opcode, NOP);
            resetAndStep(3);
            assertEquals(EmulatorEngine.FLAG_PV, engine.flags & EmulatorEngine.FLAG_PV);
            fixture.context.signalInterrupt(new byte[]{(byte) RST_38});
            cpu.step();
            assertEquals(0, engine.flags & EmulatorEngine.FLAG_PV);

            resetAndStep(4);
            fixture.context.signalInterrupt(new byte[]{(byte) RST_38});
            cpu.step();
            assertEquals("Another instruction was between", EmulatorEngine.FLAG_PV,
                    engine.flags & EmulatorEngine.FLAG_PV);
        }
    }

    @Test
    public void testNonMaskableInterruptIsAcceptedWhenInterruptsAreDisabled() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        resetAndStep(2);
        fixture.context.signalNonMaskableInterrupt();

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(0x66, engine.PC);
        assertFalse(engine.IFF[0]);
        assertTrue(engine.IFF[1]);
        assertEquals(4, fixture.readWord(STACK - 2));
    }

    @Test
    public void testInterruptWakesUpHaltedCpu() {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, HALT, NOP);
        resetAndStep(4);
        assertEquals(4, engine.PC);

        fixture.context.signalInterrupt(new byte[]{(byte) RST_38});
        cpu.step();

        assertEquals(0x38, engine.PC);
        assertEquals(5, fixture.readWord(STACK - 2));
    }

    @Test
    public void testHaltWithDisabledInterruptsStopsTheCpu() {
        fixture.setProgram(0, NOP, HALT);
        cpu.reset(0);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
    }

    @Test(timeout = 10000)
    public void testRunStopsAtBreakpointInInterruptHandler() throws Exception {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, PREFIX_ED, IM_1, EI, JP, 0x06, 0x00);
        fixture.setProgram(0x38, NOP);
        fixture.breakpoints.add(0x38);
        cpu.reset(0);

        Future<RunState> run = runForCycles(32); // LD SP, IM 1, EI, JP
        fixture.context.signalInterrupt(new byte[0]);

        assertEquals(RunState.STATE_STOPPED_BREAK, run.get(5, TimeUnit.SECONDS));
        assertEquals(0x38, engine.PC);
        assertEquals(6, fixture.readWord(engine.SP));
    }

    @Test(timeout = 10000)
    public void testRunStopsAtBreakpointInNonMaskableInterruptHandlerOfHaltedCpu() throws Exception {
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, EI, HALT, NOP);
        fixture.setProgram(0x66, NOP);
        fixture.breakpoints.add(0x66);
        cpu.reset(0);

        Future<RunState> run = runForCycles(18); // LD SP, EI, HALT
        fixture.context.signalNonMaskableInterrupt();

        assertEquals(RunState.STATE_STOPPED_BREAK, run.get(5, TimeUnit.SECONDS));
        assertEquals(0x66, engine.PC);
        assertEquals(5, fixture.readWord(engine.SP));
    }

    @Test(timeout = 20000)
    public void testFrequencyChangeTakesEffectWhileRunning() throws Exception {
        AtomicLong cycles = new AtomicLong();
        fixture.context.addPassedCyclesListener(cycles::addAndGet);
        fixture.setProgram(0, JP, 0x00, 0x00);
        cpu.setTargetFrequencyKHz(1);
        cpu.reset(0);

        Future<RunState> run = executor.submit(cpu::run);
        waitUntilRunning();
        Thread.sleep(500);
        long slowCycles = cycles.get();
        assertTrue("Too many cycles at 1 kHz: " + slowCycles, slowCycles < 5_000);

        cpu.setTargetFrequencyKHz(1_000_000);
        assertEquals(1_000_000, fixture.context.getTargetFrequencyKHz(), 0);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (cycles.get() < 1_000_000 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue("Too few cycles after the change: " + cycles.get(), cycles.get() >= 1_000_000);

        cpu.pause();
        assertEquals(RunState.STATE_STOPPED_BREAK, run.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testInAndOutUseAttachedDevicesAndAreRecorded() {
        FakeByteDevice device = new FakeByteDevice();
        device.setValue((byte) 0x42);
        assertTrue(fixture.context.attachDevice(0x10, device));
        // IN A,(10h); OUT (10h),A; IN A,(11h); LD BC,1210h; IN D,(C); OUT (C),A
        fixture.setProgram(0, 0xDB, 0x10, 0xD3, 0x10, 0xDB, 0x11, 0x01, 0x10, 0x12, PREFIX_ED, 0x50, PREFIX_ED, 0x79);
        cpu.reset(0);
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);

        cpu.step();
        assertEquals(0x42, engine.regs[REG_A]);
        device.setValue((byte) 0x24);
        cpu.step();
        assertEquals(0x42, device.getValue());
        cpu.step();
        assertEquals(0xFF, engine.regs[REG_A]);
        cpu.step();
        cpu.step();
        assertEquals(0x42, engine.regs[REG_D]);
        cpu.step();
        assertEquals((byte) 0xFF, device.getValue());

        assertEquals(List.of("in port 16 66", "out port 16 66", "in port 17 -1", "in port 16 66", "out port 16 -1"),
                observer.events);
    }

    @Test
    public void testOnlyReadsOfDataAreRecorded() {
        // LD IX,1000h; LD A,(IX+1); SET 0,(IX+0); LD HL,(1000h); JR 0; HALT; HALT again
        fixture.setProgram(0, 0xDD, 0x21, 0x00, 0x10, 0xDD, 0x7E, 0x01, 0xDD, 0xCB, 0x00, 0xC6, 0x2A, 0x00, 0x10,
                0x18, 0x00, HALT);
        fixture.setProgram(0x1000, 4, 6);
        cpu.reset(0);
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);

        for (int i = 0; i < 7; i++) {
            cpu.step();
        }

        assertEquals(List.of("read 4097 6", "read 4096 4", "read 4096 5", "read 4097 6"), observer.events);
    }

    @Test
    public void testDevicesGetTheHighAddressByteFromTheBus() {
        FakeByteDevice device = new FakeByteDevice();
        assertTrue(fixture.context.attachDevice(0xFE, device));
        // LD A,7Fh; IN A,(FEh); LD BC,FBFEh; OUT (C),A
        fixture.setProgram(0, 0x3E, 0x7F, 0xDB, 0xFE, 0x01, 0xFE, 0xFB, PREFIX_ED, 0x79);
        cpu.reset(0);

        cpu.step();
        cpu.step();
        assertEquals(0x7FFE, device.getLastAddress());
        cpu.step();
        cpu.step();
        assertEquals(0xFBFE, device.getLastAddress());
    }

    @Test
    public void testWaitStatesOfDeviceAreReportedBeforeTheInstruction() {
        List<Long> cycles = new ArrayList<>();
        fixture.context.addPassedCyclesListener(cycles::add);
        assertTrue(fixture.context.attachDevice(0xFE, new FakeByteDevice() {
            @Override
            public Byte read(int address) {
                fixture.context.addWaitStates(5);
                return super.read(address);
            }
        }));
        fixture.setProgram(0, 0xDB, 0xFE); // IN A,(FEh)
        cpu.reset(0);

        cpu.step();

        assertEquals(List.of(5L, 11L), cycles);
    }

    @Test
    public void testAcceptedInterruptsAreRecorded() {
        // LD A,20h; LD I,A; EI
        fixture.setProgram(0, LD_SP, STACK & 0xFF, STACK >>> 8, 0x3E, 0x20, PREFIX_ED, 0x47, EI, NOP);
        fixture.setProgram(0x2010, 0x00, 0x03);
        resetAndStep(5);
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);

        fixture.context.signalInterrupt(new byte[]{(byte) 0xD7});
        cpu.step();
        engine.IFF[0] = true;
        fixture.context.signalInterrupt(new byte[]{(byte) 0xCD, 0x00, 0x01});
        cpu.step();
        engine.IFF[0] = true;
        engine.interruptMode = 1;
        fixture.context.signalInterrupt(new byte[0]);
        cpu.step();
        engine.IFF[0] = true;
        engine.interruptMode = 2;
        fixture.context.signalInterrupt(new byte[]{0x10});
        cpu.step();
        fixture.context.signalNonMaskableInterrupt();
        cpu.step();

        assertEquals(List.of("interrupt RST 0x10", "interrupt CALL 0x0100", "interrupt IM 1",
                "read 8208 0", "read 8209 3", "interrupt IM 2 vector 0x2010", "interrupt NMI"), observer.events);
    }

    @Test
    public void testPortCanBeAttachedOnlyOnce() {
        assertTrue(fixture.context.attachDevice(0xFF, new FakeByteDevice()));
        assertFalse(fixture.context.attachDevice(0xFF, new FakeByteDevice()));
        fixture.context.detachDevice(0xFF);
        assertTrue(fixture.context.attachDevice(0xFF, new FakeByteDevice()));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testPortOutOfRangeIsRejected() {
        fixture.context.attachDevice(0x100, new FakeByteDevice());
    }

    @Test
    public void testSymbolsShowRegistersFlagsAndMemory() {
        Map<String, Symbol<?>> symbols = fixture.debugging.symbols;
        // LD BC,1234h; LD DE,5678h; LD HL,9ABCh; LD IX,1122h; LD SP,1000h; LD A,80h; OR A; EXX; EX AF,AF';
        // LD A,81h; OR A; IM 2; EI
        fixture.setProgram(0, 0x01, 0x34, 0x12, 0x11, 0x78, 0x56, 0x21, 0xBC, 0x9A, 0xDD, 0x21, 0x22, 0x11, LD_SP,
                0x00, 0x10, 0x3E, 0x80, 0xB7, 0xD9, 0x08, 0x3E, 0x81, 0xB7, PREFIX_ED, IM_2, EI);
        fixture.setProgram(STACK, 0xCD, 0xAB);
        resetAndStep(13);

        assertEquals(0x81L, symbols.get("a").getNumber());
        assertEquals(0x84L, symbols.get("f").getNumber());
        assertEquals(0x8184L, symbols.get("af").getNumber());
        assertEquals(0x8080L, symbols.get("af_").getNumber());
        assertEquals(0L, symbols.get("bc").getNumber());
        assertEquals(0x1234L, symbols.get("bc_").getNumber());
        assertEquals(0x5678L, symbols.get("de_").getNumber());
        assertEquals(0x9ABCL, symbols.get("hl_").getNumber());
        assertEquals(0x1122L, symbols.get("ix").getNumber());
        assertEquals(0x1000L, symbols.get("sp").getNumber());
        assertEquals(1L, symbols.get("flag_s").getNumber());
        assertEquals(0L, symbols.get("flag_z").getNumber());
        assertEquals(1L, symbols.get("flag_pv").getNumber());
        assertEquals(0L, symbols.get("flag_c").getNumber());
        assertEquals(1L, symbols.get("iff1").getNumber());
        assertEquals(1L, symbols.get("iff2").getNumber());
        assertEquals(2L, symbols.get("im").getNumber());
        assertEquals(0xABCDL, symbols.get("mem16").getNumber(new Arguments(STACK)));
        assertEquals(0xCDL, symbols.get("mem").getNumber(new Arguments(STACK)));
    }

    @Test
    public void testMemSymbolOfTheMemoryIsKept() throws Exception {
        RecordingDebugging debugging = new RecordingDebugging();
        ValueType<Long> byteType = ValueType.number(8);
        Symbol<Long> mem = Symbol.function("mem", "Memory", byteType, List.of(byteType), arguments -> 7);
        debugging.register(mem);
        new CpuFixture(debugging);

        assertSame(mem, debugging.symbols.get("mem"));
        assertTrue(debugging.symbols.containsKey("mem16"));
    }

    @Test
    public void testDebuggerHasTheDefaultColumnsAndCpuPanelHasRegisters() {
        assertEquals(new ArrayList<>(Debugging.DEFAULT_DEBUG_COLUMNS), fixture.debugging.columns);
        assertTrue(fixture.debugging.statusEntries.contains("Special registers/IX=ix"));
        assertTrue(fixture.debugging.statusEntries.contains("Alternate registers/HL'=hl_"));
        assertTrue(fixture.debugging.statusEntries.contains("CPU/State=state"));
    }

    private void resetAndStep(int count) {
        cpu.reset(0);
        for (int i = 0; i < count; i++) {
            cpu.step();
        }
    }

    /**
     * Runs the CPU and waits until it executes at least given number of cycles. An interrupt signalled right after the CPU
     * starts running could come before the program is ready for it.
     */
    private Future<RunState> runForCycles(long count) throws InterruptedException {
        AtomicLong cycles = new AtomicLong();
        fixture.context.addPassedCyclesListener(cycles::addAndGet);
        Future<RunState> run = executor.submit(cpu::run);
        while (cycles.get() < count) {
            Thread.sleep(1);
        }
        return run;
    }

    private void waitUntilRunning() throws InterruptedException {
        while (fixture.context.getRunState() != RunState.STATE_RUNNING) {
            Thread.sleep(1);
        }
    }

    private static final class RecordingObserver implements StepObserver {
        final List<String> events = new ArrayList<>();

        @Override
        public void beforeStep(int address) {
        }

        @Override
        public void read(int address, Object value) {
            events.add("read " + address + " " + value);
        }

        @Override
        public void input(String source, int address, Object value) {
            events.add("in " + source + " " + address + " " + value);
        }

        @Override
        public void output(String source, int address, Object value) {
            events.add("out " + source + " " + address + " " + value);
        }

        @Override
        public void interrupt(String description) {
            events.add("interrupt " + description);
        }

        @Override
        public void afterStep(int nextAddress, long cycles, RunState state) {
        }
    }

    private static final class Arguments implements Symbol.Arguments {
        private final long[] numbers;

        Arguments(long... numbers) {
            this.numbers = numbers;
        }

        @Override
        public long number(int index) {
            return numbers[index];
        }

        @Override
        public String text(int index) {
            throw new IndexOutOfBoundsException();
        }
    }
}
