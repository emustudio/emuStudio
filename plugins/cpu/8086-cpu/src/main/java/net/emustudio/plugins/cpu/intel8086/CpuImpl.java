/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.*;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.emustudio.plugins.cpu.intel8086.gui.DecoderImpl;
import net.emustudio.plugins.cpu.intel8086.gui.StatusPanel;

import javax.swing.*;

public final class CpuImpl extends AbstractCPU implements Debugging {
    private static final Context8086.Bus OPEN_BUS = new Context8086.Bus() {
    };
    private static final String[] WORDS = {"AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI"};
    private static final String[] SEGMENTS = {"ES", "CS", "SS", "DS"};
    private final Context8086Impl context = new Context8086Impl();
    private final AccurateFrequencyRunner clock = new AccurateFrequencyRunner();
    private EmulatorEngine processor;
    private MemoryContext<Byte> memory;
    private DebuggingSupport debugger;
    private boolean observingWait;
    private Decoder decoder, fetched;
    private JPanel statusPanel;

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
        int frequencyKhz = settings.getInt("frequency_khz").orElse(narrowBus ? 4773 : 5000);
        if (frequencyKhz <= 0) throw new PluginInitializationException("frequency_khz must be positive");
        context.setCPUFrequency(frequencyKhz);
        var pool = applicationApi.getContextPool();
        memory = pool.getMemory(pluginID, Byte.class);
        if (memory.getSize() < getAddressSpaceSize()) {
            throw new PluginInitializationException("8088 / 8086 requires a 1 MiB address space");
        }
        Context8086.Bus bus;
        try {
            bus = pool.get(pluginID, Context8086.Bus.class);
        } catch (ContextNotFoundException absent) {
            bus = OPEN_BUS;
        }
        processor = new EmulatorEngine(narrowBus, memory, bus);
        processor.reset();
        context.setEngine(processor);
        decoder = limitLength(new DecoderImpl(memory));
        fetched = new DecoderImpl(new FetchedBytes(processor.instruction));
        debugger = debugging(processor, model);
        processor.debugger = debugger;
        context.addPassedCyclesListener(context.frequencyCalculator);
        if (applicationApi.getGUI() != null) {
            statusPanel = new StatusPanel(applicationApi.getGUI(), context, this::registerSnapshot,
                    context::setCPUFrequency);
        }
    }

    private DebuggingSupport debugging(EmulatorEngine cpu, String model) {
        DebuggingSupport debugging = new DebuggingSupport(model, StepView.AccessFormat.WIDE_BYTE, null);
        for (int i = 0; i < WORDS.length; i++) {
            int register = i;
            debugging.register(WORDS[i], 2, () -> cpu.general[register]);
        }
        for (int i = 0; i < SEGMENTS.length; i++) {
            int register = i;
            debugging.register(SEGMENTS[i], 2, () -> cpu.segments[register]);
        }
        debugging.register("IP", 2, () -> cpu.ip);
        debugging.register("FLAGS", 2, () -> cpu.flags);
        debugging.register("PC", 4, cpu::address);
        debugging.setDescription("AX CX DX BX SP BP SI DI ES CS SS DS IP FLAGS PC\n"
                + "PC is the physical address of the next instruction.");
        debugging.addMemoryFunctions(memory);
        return debugging;
    }

    // The generated decoder recurses once per prefix; the engine rejects instructions over 15 bytes.
    private Decoder limitLength(Decoder generated) {
        return address -> {
            for (int prefixes = 0; Instruction.isPrefix(memory.read(address + prefixes) & 0xff); ) {
                if (++prefixes == Instruction.MAX_BYTES) {
                    throw new InvalidInstructionException("Too many 8086 instruction prefixes");
                }
            }
            DecodedInstruction instruction = generated.decode(address);
            if (instruction.length() > Instruction.MAX_BYTES) {
                throw new InvalidInstructionException("8086 instruction exceeds 15 bytes");
            }
            return instruction;
        };
    }

    @Override
    protected void resetInternal(int location) {
        finishObservedWait(false);
        processor.reset();
        context.clearInterrupt();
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
        context.frequencyCalculator.start();
        boolean notify = memory.areMemoryNotificationsEnabled();
        memory.setMemoryNotificationsEnabled(false);
        try {
            return clock.run(() -> (double) context.getCPUFrequency(), () -> cycle(true));
        } finally {
            memory.setMemoryNotificationsEnabled(notify);
            context.frequencyCalculator.stop();
        }
    }

    @Override
    protected RunState stepInternal() {
        return cycle(false);
    }

    private RunState cycle(boolean running) {
        if (processor.stopped()) return RunState.STATE_STOPPED_NORMAL;
        if (processor.doInterrupt(context::takeInterruptVector)) {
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
        boolean observing = debugger.isActive();
        if (observing && !debugger.begin(processor.address())) return RunState.STATE_STOPPED_BREAK;
        boolean completed = false;
        boolean stop;
        try {
            processor.dispatch();
            elapsed(running);
            observingWait = observing && processor.isWaiting();
            completed = true;
        } finally {
            stop = observing && !observingWait && end(completed);
        }
        if (processor.stopped()) return RunState.STATE_STOPPED_NORMAL;
        return stop ? RunState.STATE_STOPPED_BREAK : RunState.STATE_RUNNING;
    }

    private boolean finishObservedWait(boolean completed) {
        if (!observingWait) return false;
        observingWait = false;
        return end(completed);
    }

    private boolean end(boolean completed) {
        debugger.describe(completed ? executed() : null);
        return debugger.end(completed, processor.address());
    }

    // Decodes the bytes taken from the prefetch queue, which can differ from memory.
    private DecodedInstruction executed() {
        try {
            DecodedInstruction decoded = fetched.decode(0);
            return decoded.length() == processor.instruction.length ? decoded : null;
        } catch (InvalidInstructionException | RuntimeException invalid) {
            return null;
        }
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

    @Override
    protected void destroyInternal() {
        context.removePassedCyclesListener(context.frequencyCalculator);
    }

    @Override
    protected AbstractCPUContext cpuContext() {
        return context;
    }

    @Override
    public JPanel getStatusPanel() {
        return statusPanel;
    }

    @Override
    public int getAddressSpaceSize() {
        return EmulatorEngine.ADDRESS_MASK + 1;
    }

    @Override
    public Decoder getDecoder() {
        return decoder;
    }

    EmulatorEngine getEngine() {
        return processor;
    }

    @Override
    public Expression compile(String source) {
        return debugger.compile(source);
    }

    @Override
    public String getExpressionsHelp() {
        return debugger.getExpressionsHelp();
    }

    @Override
    public AutoCloseable observe(Observer observer, Capture capture) {
        return debugger.observe(observer, capture);
    }
}
