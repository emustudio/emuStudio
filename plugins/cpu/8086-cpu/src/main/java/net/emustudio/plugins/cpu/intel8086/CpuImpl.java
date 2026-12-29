/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Intel 8088 and 8086 CPU.
 * <p>
 * Registers are plain fields of the {@link EmulatorEngine}, changed only by the emulation thread. Symbols read them from
 * other threads; the values are current when the CPU is stopped.
 */
@ThreadSafe
public final class CpuImpl extends AbstractCPU {
    static final String SETTING_MODEL = "model";
    static final String MODEL_8086 = "8086";
    static final String MODEL_8088 = "8088";

    private static final int ADDRESS_SPACE = EmulatorEngine.ADDRESS_MASK + 1;
    private static final Context8086.Bus OPEN_BUS = new Context8086.Bus() {
    };
    private static final String[] WORDS = {"AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI"};
    private static final String[] SEGMENTS = {"ES", "CS", "SS", "DS"};
    private static final int[] WORDS_ORDER = {0, 3, 1, 2, 4, 5, 6, 7}; // AX BX CX DX SP BP SI DI
    private static final int[] SEGMENTS_ORDER = {1, 3, 0, 2}; // CS DS ES SS
    private static final Pattern NUMBER_WITHOUT_DIGIT = Pattern.compile("\\b(?=[A-F][0-9A-F]*h\\b)"); // not AH, BH, CH, DH

    private final Context8086Impl context = new Context8086Impl(this);
    private volatile EmulatorEngine engine;
    private volatile Decoder decoder;
    private MemoryContext<Byte> memory;
    private MemoryContext<Byte> observedMemory; // the same memory, but it reports reads

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        ContextPool contextPool = applicationApi.getContextPool();
        contextPool.register(CPUContext.class, context);
        contextPool.register(Context8086.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        boolean narrowBus = !settings.getString(SETTING_MODEL).orElse(MODEL_8088).equals(MODEL_8086);
        ContextPool contextPool = applicationApi.getContextPool();
        memory = contextPool.getOrThrow(MemoryContext.class);
        checkSize(memory);
        Context8086.Bus bus = contextPool.get(Context8086.Bus.class).orElse(OPEN_BUS);

        EmulatorEngine newEngine = new EmulatorEngine(narrowBus, memory, bus);
        newEngine.portObserver = new EmulatorEngine.PortObserver() {
            @Override
            public void read(int port, int value) {
                reportInput("port", port, (byte) value);
            }

            @Override
            public void written(int port, int value) {
                reportOutput("port", port, (byte) value);
            }
        };
        observedMemory = observeReads(memory);
        newEngine.dataMemory = memory;
        newEngine.reset();
        engine = newEngine;
        decoder = wrapDecoder(memory, new DecoderImpl(memory));
        registerSymbols(applicationApi.getDebugging(), newEngine, memory);
    }

    private static void checkSize(MemoryContext<Byte> memory) throws PluginInitializationException {
        try {
            memory.peek(EmulatorEngine.ADDRESS_MASK);
        } catch (IndexOutOfBoundsException e) {
            throw new PluginInitializationException("The CPU needs a memory of 1 MB (20-bit addresses)", e);
        }
    }

    // The generated decoder recurses once per prefix; the engine rejects instructions over 15 bytes.
    // It also writes numbers like ABCDh, which assemblers take for labels, so they get a leading zero.
    private static Decoder wrapDecoder(MemoryContext<Byte> memory, Decoder generated) {
        return address -> {
            try {
                for (int prefixes = 0; Instruction.isPrefix(memory.peek(address + prefixes) & 0xFF); ) {
                    if (++prefixes == Instruction.MAX_BYTES) {
                        throw new InvalidInstructionException("Too many 8086 instruction prefixes");
                    }
                }
                DecodedInstruction instruction = generated.decode(address);
                if (instruction.getLength() > Instruction.MAX_BYTES) {
                    throw new InvalidInstructionException("8086 instruction exceeds 15 bytes");
                }
                return new DecodedInstruction(instruction.getAddress(), instruction.getLength(),
                        NUMBER_WITHOUT_DIGIT.matcher(instruction.getText()).replaceAll("0"), instruction.getOpcode());
            } catch (IndexOutOfBoundsException e) {
                throw new InvalidInstructionException("8086 instruction exceeds the memory");
            }
        };
    }

    private static void registerSymbols(Debugging debugging, EmulatorEngine engine, MemoryContext<Byte> memory) {
        ValueType<Long> wordType = ValueType.number(16);
        for (int i = 0; i < WORDS.length; i++) {
            int register = i;
            debugging.register(Symbol.value(symbol(WORDS[i]), "Register " + WORDS[i], wordType,
                    () -> engine.general[register]));
        }
        for (int i = 0; i < SEGMENTS.length; i++) {
            int register = i;
            debugging.register(Symbol.value(symbol(SEGMENTS[i]), "Segment register " + SEGMENTS[i], wordType,
                    () -> engine.segments[register]));
        }
        debugging.register(Symbol.value("ip", "Instruction pointer (offset in CS)", wordType, () -> engine.ip));
        debugging.register(Symbol.value("flags", "Flags (O D I T S Z A P C)", wordType, () -> engine.flags));
        registerFlag(debugging, engine, "O", "Overflow flag", 0x800);
        registerFlag(debugging, engine, "D", "Direction flag", 0x400);
        registerFlag(debugging, engine, "I", "Interrupt-enable flag", 0x200);
        registerFlag(debugging, engine, "T", "Trap flag", 0x100);
        registerFlag(debugging, engine, "S", "Sign flag", 0x80);
        registerFlag(debugging, engine, "Z", "Zero flag", 0x40);
        registerFlag(debugging, engine, "A", "Auxiliary carry flag", 0x10);
        registerFlag(debugging, engine, "P", "Parity flag", 4);
        registerFlag(debugging, engine, "C", "Carry flag", 1);
        registerMemorySymbols(debugging, memory);

        // The status panel shows three registers in a row
        for (int register : WORDS_ORDER) {
            debugging.addStatusEntry("Registers", WORDS[register], symbol(WORDS[register]));
        }
        debugging.addStatusEntry("Registers", "FLAGS", "flags");
        for (int register : SEGMENTS_ORDER) {
            debugging.addStatusEntry("Addresses", SEGMENTS[register], symbol(SEGMENTS[register]));
        }
        debugging.addStatusEntry("Addresses", "IP", "ip");
        debugging.addStatusEntry("Addresses", "PC", "pc");
        debugging.addStatusEntry("Addresses", "(SS:SP)", "mem16(seg(ss, sp))");
        for (String flag : new String[]{"O", "D", "I", "T", "S", "Z", "A", "P", "C"}) {
            debugging.addStatusEntry("Flags", flag, "dec(" + symbol("FLAG_" + flag) + ")");
        }
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Frequency", "freq");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");
    }

    private static String symbol(String register) {
        return register.toLowerCase(Locale.ENGLISH);
    }

    private static void registerFlag(Debugging debugging, EmulatorEngine engine, String flag, String description,
                                     int mask) {
        debugging.register(Symbol.value(symbol("FLAG_" + flag), description, ValueType.number(1),
                () -> (engine.flags & mask) == 0 ? 0 : 1));
    }

    /**
     * Registers {@code seg(segment, offset)}, {@code mem16(address)}, and {@code mem(address)} if the memory did not
     * register it already.
     */
    private static void registerMemorySymbols(Debugging debugging, MemoryContext<Byte> memory) {
        ValueType<Long> addressType = ValueType.number(20);
        ValueType<Long> wordType = ValueType.number(16);
        try {
            debugging.compile("mem(0)");
        } catch (ExpressionException e) {
            debugging.register(Symbol.function("mem", "Byte at the address", ValueType.number(8), List.of(addressType),
                    arguments -> peek(memory, (int) arguments.number(0))));
        }
        debugging.register(Symbol.function("mem16", "Word at the address (little endian)", wordType,
                List.of(addressType), arguments -> {
                    int address = (int) arguments.number(0);
                    return peek(memory, address) | peek(memory, address + 1) << 8;
                }));
        debugging.register(Symbol.function("seg", "Address of an offset in a segment, e.g. seg(ds, si)", addressType,
                List.of(wordType, wordType),
                arguments -> ((arguments.number(0) << 4) + arguments.number(1)) & EmulatorEngine.ADDRESS_MASK));
    }

    private static int peek(MemoryContext<Byte> memory, int address) {
        return memory.peek(address & EmulatorEngine.ADDRESS_MASK) & 0xFF;
    }

    @Override
    protected RunState stepInternal() {
        EmulatorEngine current = engine;
        current.dataMemory = observedMemory;
        return executeInstruction(current);
    }

    private RunState executeInstruction(EmulatorEngine current) {
        if (current.stopped()) {
            return RunState.STATE_STOPPED_NORMAL;
        }
        if (current.doInterrupt(context::takeInterruptVector)) {
            reportInterrupt("INT " + current.interruptVector());
        } else {
            current.dispatch();
        }
        addCycles(current.elapsed());
        return current.stopped() ? RunState.STATE_STOPPED_NORMAL : RunState.STATE_RUNNING;
    }

    /**
     * A halted or waiting CPU, and a repeated string instruction, need more steps at one address. A breakpoint at that
     * address must stop the CPU only once, so it is not checked during such steps. Reads are observed only in single
     * steps, and checking that at every read slows the CPU down.
     */
    @Override
    protected RunState runInternal() {
        EmulatorEngine current = engine;
        current.dataMemory = memory;
        RunState state;
        int address;
        do {
            state = executeInstruction(current);
            boolean continues = current.halted || current.isWaiting() || current.isRepeating();
            address = continues ? ADDRESS_SPACE : current.address();
        } while (state == RunState.STATE_RUNNING && canContinue(address));
        return state;
    }

    @Override
    protected void resetInternal(int address) {
        engine.reset();
        context.clearInterrupt();
        if (address > 0) {
            engine.goTo(address & EmulatorEngine.ADDRESS_MASK);
        }
    }

    @Override
    protected int getInstructionLocation() {
        EmulatorEngine current = engine;
        return current == null ? 0 : current.address();
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        engine.goTo(address);
    }

    @Override
    public int getAddressSpaceSize() {
        return ADDRESS_SPACE;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
        // nothing to release
    }

    EmulatorEngine getEngine() {
        return engine;
    }

    Decoder getDecoder() {
        Decoder current = decoder;
        if (current == null) {
            throw new IllegalStateException("The CPU is not initialized");
        }
        return current;
    }

    void signalNonMaskableInterrupt() {
        EmulatorEngine current = engine;
        if (current != null) {
            current.requestNonMaskableInterrupt();
        }
    }
}
