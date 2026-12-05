/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.cpu.*;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import net.emustudio.plugins.cpu.i8086.gui.StatusPanel;

import javax.swing.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

@PluginRoot(type = PLUGIN_TYPE.CPU, title = "Intel 8088 / 8086",
        description = "Intel 8088 and 8086 real-mode CPU with a 20-bit address space.")
public final class CpuImpl extends AbstractCPU implements Debugging {
    private static final Context8086.Bus OPEN_BUS = new Context8086.Bus() {};
    private final Context context = new Context();
    private final AccurateFrequencyRunner clock = new AccurateFrequencyRunner();
    private final FrequencyCalculator frequency = new FrequencyCalculator();
    private final AtomicInteger interruptVector = new AtomicInteger(-1);
    private EmulatorEngine processor;
    private MemoryContext<Byte> memory;
    private volatile Context8086.Bus bus = OPEN_BUS;
    private CpuDebugging debugger;
    private boolean observingWait;
    private Decoder decoder;
    private JPanel statusPanel;
    private volatile int frequencyKhz;

    public CpuImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, context, CPUContext.class);
        api.getContextPool().register(id, context, Context8086.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        String model = settings.getString("model").orElse("8088");
        boolean narrowBus = model.equals("8088");
        if (!narrowBus && !model.equals("8086")) throw new PluginInitializationException("model must be 8088 or 8086");
        frequencyKhz = settings.getInt("frequency_khz").orElse(narrowBus ? 4773 : 5000);
        if (frequencyKhz <= 0) throw new PluginInitializationException("frequency_khz must be positive");
        memory = applicationApi.getContextPool().getMemory(pluginID, Byte.class);
        if (memory.getSize() < getAddressSpaceSize()) {
            throw new PluginInitializationException("8088 / 8086 requires a 1 MiB address space");
        }
        processor = new EmulatorEngine(narrowBus, memory, context);
        processor.reset();
        debugger = new CpuDebugging(processor, memory, model);
        processor.debugger = debugger;
        Decoder generated = new DecoderImpl(memory);
        decoder = address -> {
            // The generated decoder recurses on each prefix. Stop before a long run can reach it.
            if (address >= 0 && address <= memory.getSize() - Instruction.MAX_BYTES) {
                int prefixes = 0;
                while (prefixes < Instruction.MAX_BYTES
                        && Instruction.isPrefix(memory.read(address + prefixes) & 0xff)) {
                    prefixes++;
                }
                if (prefixes == Instruction.MAX_BYTES) {
                    throw new InvalidInstructionException("Too many 8086 instruction prefixes");
                }
            }
            return Instruction.describe(generated.decode(address));
        };
        context.addPassedCyclesListener(frequency);
        if (applicationApi.getGUI() != null) {
            statusPanel = new StatusPanel(applicationApi.getGUI(), context, this::registerSnapshot,
                    value -> frequencyKhz = value);
        }
    }

    @Override
    protected void resetInternal(int location) {
        finishObservedWait(false);
        processor.reset();
        interruptVector.set(-1);
        if (location > 0) processor.goTo(location & EmulatorEngine.ADDRESS_MASK);
    }

    @Override
    protected boolean setInstructionLocationInternal(int location) {
        if (location < 0 || location > EmulatorEngine.ADDRESS_MASK) return false;
        finishObservedWait(false);
        processor.goTo(location);
        return true;
    }

    @Override
    protected RunState executeInternal() {
        frequency.start();
        boolean notify = memory.areMemoryNotificationsEnabled();
        memory.setMemoryNotificationsEnabled(false);
        try {
            return clock.run(() -> (double) frequencyKhz, () -> cycle(true));
        } finally {
            memory.setMemoryNotificationsEnabled(notify);
            frequency.stop();
        }
    }

    @Override
    protected RunState stepInternal() { return cycle(false); }

    private RunState cycle(boolean running) {
        if (processor.stopped()) return RunState.STATE_STOPPED_NORMAL;
        if (processor.doInterrupt(() -> interruptVector.getAndSet(-1))) {
            finishObservedWait(false);
            elapsed(running);
            return RunState.STATE_RUNNING;
        }
        if (processor.halted || processor.isWaiting()) {
            processor.dispatch();
            elapsed(running);
            return !processor.isWaiting() && finishObservedWait(true)
                    ? RunState.STATE_STOPPED_BREAK : RunState.STATE_RUNNING;
        }
        boolean observing = debugger.active();
        if (observing && !debugger.begin()) return RunState.STATE_STOPPED_BREAK;
        boolean completed = false;
        boolean stop;
        try {
            processor.dispatch();
            elapsed(running);
            observingWait = observing && processor.isWaiting();
            completed = true;
        } finally {
            stop = observing && !observingWait && debugger.end(completed);
        }
        if (processor.stopped()) return RunState.STATE_STOPPED_NORMAL;
        return stop ? RunState.STATE_STOPPED_BREAK : RunState.STATE_RUNNING;
    }

    private boolean finishObservedWait(boolean completed) {
        if (!observingWait) return false;
        observingWait = false;
        return debugger.end(completed);
    }

    private void elapsed(boolean running) {
        int cycles = processor.elapsed();
        context.passedCycles(cycles);
        if (running) clock.addExecutedCycles(cycles);
    }

    private int[] registerSnapshot() {
        int[] snapshot = new int[15];
        System.arraycopy(processor.general, 0, snapshot, 0, 8);
        System.arraycopy(processor.segments, 0, snapshot, 8, 4);
        snapshot[12] = processor.ip;
        snapshot[13] = processor.flags;
        snapshot[14] = processor.address();
        return snapshot;
    }

    @Override protected void destroyInternal() { context.removePassedCyclesListener(frequency); }
    @Override protected AbstractCPUContext cpuContext() { return context; }
    @Override public JPanel getStatusPanel() { return statusPanel; }
    @Override public int getAddressSpaceSize() { return EmulatorEngine.ADDRESS_MASK + 1; }
    @Override public Decoder getDecoder() { return decoder; }
    EmulatorEngine getEngine() { return processor; }
    @Override public Expression compile(String source) { return debugger.compile(source); }
    @Override public String getExpressionsHelp() { return debugger.getExpressionsHelp(); }
    @Override public AutoCloseable observe(Observer observer, Capture capture) { return debugger.observe(observer, capture); }

    private final class Context extends AbstractCPUContext implements Context8086, Context8086.Bus {
        @Override
        public String getName() {
            return "Intel 8086/8088 CPU";
        }

        @Override public void signalNonMaskableInterrupt() { processor.requestNonMaskableInterrupt(); }

        @Override public void attachBus(Bus next) {
            if (bus != OPEN_BUS) throw new IllegalStateException("8086 bus already attached");
            bus = Objects.requireNonNull(next);
        }
        @Override public void detachBus(Bus previous) {
            if (bus == previous) bus = OPEN_BUS;
        }
        @Override public int readPort(int port) { return bus.readPort(port); }
        @Override public void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
            bus.escape(opcode, modRm, instructionAddress, operandAddress, firstWord);
        }
        @Override public boolean isTestActive() { return bus.isTestActive(); }
        @Override public void writePort(int port, int value) { bus.writePort(port, value); }
        @Override public int ioWaitStates() { return bus.ioWaitStates(); }
        @Override public int acknowledgeInterrupt() { return bus.acknowledgeInterrupt(); }
        @Override public boolean isReady() { return bus.isReady(); }
        @Override public boolean isBusRequested() { return bus.isBusRequested(); }
        @Override public void grantBusCycle() { bus.grantBusCycle(); }
        @Override public void advance(int cycles) { bus.advance(cycles); }
        @Override public int getInstructionLocation() { return processor == null ? -1 : processor.address(); }
        @Override public int getCPUFrequency() { return frequencyKhz; }
        @Override public float getCpuFrequencyKhz() { return frequency.sample(); }
        @Override public boolean isPassedCyclesSupported() { return true; }
        @Override public boolean isInterruptSupported() { return true; }
        @Override public void signalInterrupt(byte[] data) {
            if (data.length == 1) interruptVector.set(data[0] & 0xff);
        }
    }
}
