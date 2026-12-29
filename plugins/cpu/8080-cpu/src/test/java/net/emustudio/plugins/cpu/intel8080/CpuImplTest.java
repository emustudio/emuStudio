/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.emustudio.emulib.plugin.device.DeviceContext;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class CpuImplTest {
    private static final int EI = 0xFB;
    private static final int NOP = 0x00;
    private static final int JMP = 0xC3;
    private static final int LXI_SP = 0x31;
    private static final int RST_7 = 0xFF;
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
        fixture.setProgram(0, LXI_SP, 0x34, 0x12);

        assertEquals("lxi sp, 1234h", fixture.context.getDecoder().decode(0).getText());
    }

    @Test
    public void testInterruptIsAcceptedAsAStepOfItsOwn() {
        fixture.setProgram(0, LXI_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        fixture.setProgram(0x38, NOP);
        cpu.reset(0);
        cpu.step();
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) RST_7});

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step()); // EI enables interrupts after the next instruction
        assertEquals(5, engine.PC);

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(0x38, engine.PC);
        assertFalse(engine.INTE);
        assertEquals(STACK - 2, engine.SP);
        assertEquals(5, fixture.readWord(STACK - 2));

        cpu.step();
        assertEquals(0x39, engine.PC);
    }

    @Test
    public void testInterruptCanCallAnAddress() {
        fixture.setProgram(0, LXI_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        cpu.reset(0);
        cpu.step();
        cpu.step();
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) 0xCD, 0x34, 0x02});
        cpu.step();

        assertEquals(0x234, engine.PC);
        assertEquals(5, fixture.readWord(STACK - 2));
    }

    @Test
    public void testInterruptIsLostIfInterruptsAreDisabled() {
        fixture.setProgram(0, NOP, EI, NOP, NOP);
        cpu.reset(0);
        fixture.context.signalInterrupt(new byte[]{(byte) RST_7});
        cpu.step();
        cpu.step();
        cpu.step();
        cpu.step();

        assertEquals(4, engine.PC);
        assertTrue(engine.INTE);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testInterruptWithUnsupportedInstructionIsRejected() {
        fixture.context.signalInterrupt(new byte[]{NOP});
    }

    @Test(timeout = 10000)
    public void testRunStopsAtBreakpointInInterruptHandler() throws Exception {
        runUntilBreakpointInInterruptHandler();
    }

    @Test(timeout = 10000)
    public void testRunStopsAtBreakpointInInterruptHandlerAtFullSpeed() throws Exception {
        cpu.setTargetFrequencyKHz(Double.POSITIVE_INFINITY); // instructions run in batches then
        runUntilBreakpointInInterruptHandler();
    }

    private void runUntilBreakpointInInterruptHandler() throws Exception {
        fixture.setProgram(0, LXI_SP, STACK & 0xFF, STACK >>> 8, EI, JMP, 0x04, 0x00);
        fixture.setProgram(0x38, NOP);
        fixture.breakpoints.add(0x38);
        cpu.reset(0);

        Future<RunState> run = runForCycles(24); // LXI SP, EI, JMP
        fixture.context.signalInterrupt(new byte[]{(byte) RST_7});

        assertEquals(RunState.STATE_STOPPED_BREAK, run.get(5, TimeUnit.SECONDS));
        assertEquals(0x38, engine.PC);
        assertEquals(4, fixture.readWord(engine.SP));
    }

    @Test(timeout = 20000)
    public void testFrequencyChangeTakesEffectWhileRunning() throws Exception {
        AtomicLong cycles = new AtomicLong();
        fixture.context.addPassedCyclesListener(cycles::addAndGet);
        fixture.setProgram(0, JMP, 0x00, 0x00);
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
        ByteDevice device = new ByteDevice((byte) 0x42);
        assertTrue(fixture.context.attachDevice(0x10, device));
        fixture.setProgram(0, 0xDB, 0x10, 0xD3, 0x10, 0xDB, 0x11);
        cpu.reset(0);
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);

        cpu.step();
        assertEquals(0x42, engine.regs[EmulatorEngine.REG_A]);
        cpu.step();
        assertEquals(List.of(0x10, 0x42), device.written);
        cpu.step();
        assertEquals(0xFF, engine.regs[EmulatorEngine.REG_A]);

        assertEquals(List.of("in port 16 66", "out port 16 66", "in port 17 -1"), observer.events);
    }

    @Test
    public void testOnlyReadsOfDataAreRecorded() {
        // LXI H,1000h; MOV A,M; INR M; LHLD 1000h; MOV A,A
        fixture.setProgram(0, 0x21, 0x00, 0x10, 0x7E, 0x34, 0x2A, 0x00, 0x10, 0x7F);
        fixture.setProgram(0x1000, 5, 6);
        cpu.reset(0);
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);

        for (int i = 0; i < 5; i++) {
            cpu.step();
        }

        assertEquals(List.of("read 4096 5", "read 4096 5", "read 4096 6", "read 4097 6"), observer.events);
    }

    @Test
    public void testAcceptedInterruptIsRecorded() {
        fixture.setProgram(0, LXI_SP, STACK & 0xFF, STACK >>> 8, EI, NOP, NOP);
        cpu.reset(0);
        cpu.step();
        cpu.step();
        cpu.step();
        RecordingObserver observer = new RecordingObserver();
        cpu.setStepObserver(observer);
        fixture.context.signalInterrupt(new byte[]{(byte) 0xD7});
        cpu.step();
        fixture.context.signalInterrupt(new byte[]{(byte) 0xCD, 0x00, 0x01});
        engine.INTE = true;
        cpu.step();

        assertEquals(List.of("interrupt RST 2", "interrupt CALL 0x0100"), observer.events);
    }

    @Test
    public void testPortCanBeAttachedOnlyOnce() {
        ByteDevice device = new ByteDevice((byte) 0);

        assertTrue(fixture.context.attachDevice(0xFF, device));
        assertFalse(fixture.context.attachDevice(0xFF, new ByteDevice((byte) 1)));
        fixture.context.detachDevice(0xFF);
        assertTrue(fixture.context.attachDevice(0xFF, new ByteDevice((byte) 1)));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testPortOutOfRangeIsRejected() {
        fixture.context.attachDevice(0x100, new ByteDevice((byte) 0));
    }

    @Test
    public void testUnknownInstructionStopsTheCpuAtIt() {
        fixture.setProgram(0, NOP, 0x08);
        cpu.reset(0);

        assertEquals(RunState.STATE_STOPPED_BAD_INSTR, cpu.run());
        assertEquals(1, engine.PC);
    }

    @Test
    public void testSymbolsShowRegistersFlagsAndMemory() {
        Map<String, Symbol<?>> symbols = fixture.debugging.symbols;
        // LXI B,1234h; LXI D,5678h; LXI H,9ABCh; LXI SP,1000h; MVI A,80h; ORA A; EI
        fixture.setProgram(0, 0x01, 0x34, 0x12, 0x11, 0x78, 0x56, 0x21, 0xBC, 0x9A, LXI_SP, 0x00, 0x10, 0x3E, 0x80,
                0xB7, EI);
        fixture.setProgram(STACK, 0xCD, 0xAB);
        cpu.reset(0);
        for (int i = 0; i < 7; i++) {
            cpu.step();
        }

        assertEquals(0x80L, symbols.get("a").getNumber());
        assertEquals(0x12L, symbols.get("b").getNumber());
        assertEquals(0x34L, symbols.get("c").getNumber());
        assertEquals(0x1234L, symbols.get("bc").getNumber());
        assertEquals(0x5678L, symbols.get("de").getNumber());
        assertEquals(0x9ABCL, symbols.get("hl").getNumber());
        assertEquals(0x1000L, symbols.get("sp").getNumber());
        assertEquals(0x8082L, symbols.get("psw").getNumber());
        assertEquals(0x82L, symbols.get("f").getNumber());
        assertEquals(1L, symbols.get("flag_s").getNumber());
        assertEquals(0L, symbols.get("flag_z").getNumber());
        assertEquals(0L, symbols.get("flag_c").getNumber());
        assertEquals(1L, symbols.get("inte").getNumber());
        assertEquals(0xABCDL, symbols.get("mem16").getNumber(new Arguments(STACK)));
        assertEquals(0xCDL, symbols.get("mem").getNumber(new Arguments(STACK)));
    }

    @Test
    public void testMemSymbolOfTheMemoryIsKept() throws Exception {
        RecordingDebugging debugging = new RecordingDebugging();
        Symbol<Long> mem = Symbol.function("mem", "Memory", ValueType8.TYPE, List.of(ValueType8.TYPE), arguments -> 7);
        debugging.register(mem);
        new CpuFixture(debugging);

        assertSame(mem, debugging.symbols.get("mem"));
        assertTrue(debugging.symbols.containsKey("mem16"));
    }

    @Test
    public void testDebuggerHasTheDefaultColumnsAndCpuPanelHasRegisters() {
        assertEquals(new ArrayList<>(Debugging.DEFAULT_DEBUG_COLUMNS), fixture.debugging.columns);
        assertTrue(fixture.debugging.statusEntries.contains("Registers/HL=hl"));
        assertTrue(fixture.debugging.statusEntries.contains("CPU/State=state"));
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

    private static final class ValueType8 {
        static final net.emustudio.emulib.application.debugging.ValueType<Long> TYPE =
                net.emustudio.emulib.application.debugging.ValueType.number(8);
    }

    private static final class ByteDevice implements DeviceContext<Byte> {
        final List<Integer> written = new ArrayList<>();
        private final byte value;

        ByteDevice(byte value) {
            this.value = value;
        }

        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int address) {
            return value;
        }

        @Override
        public void write(int address, Byte value) {
            written.add(address);
            written.add(value & 0xFF);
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
