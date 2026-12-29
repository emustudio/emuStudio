/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import net.jcip.annotations.ThreadSafe;

import java.util.List;

import static net.emustudio.plugins.cpu.intel8080.EmulatorEngine.*;

/**
 * Intel 8080 CPU.
 * <p>
 * Registers are plain fields of the {@link EmulatorEngine}, changed only by the emulation thread. Symbols read them from
 * other threads; the values are current when the CPU is stopped.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    private static final int BATCH_INSTRUCTIONS = 128;
    private static final double BATCH_MIN_KHZ = 10_000;

    private final Context8080Impl context = new Context8080Impl(this);
    private final EmulatorEngine engine = new EmulatorEngine(this);
    private final PanelBus panelBus = new PanelBus(engine);

    private volatile Decoder decoder;
    private MemoryContext<Byte> memory;
    private MemoryContext<Byte> observedMemory; // the same memory, but it reports reads

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        ContextPool contextPool = applicationApi.getContextPool();
        contextPool.register(CPUContext.class, context);
        contextPool.register(Context8080.class, context);
        contextPool.register(FrontPanelBus.class, new FrontPanelBusImpl(this));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        observedMemory = observeReads(memory);
        panelBus.setMemory(memory);
        decoder = new DecoderImpl(memory);
        registerSymbols(applicationApi.getDebugging(), memory);
    }

    private void registerSymbols(Debugging debugging, MemoryContext<Byte> memory) {
        ValueType<Long> byteType = ValueType.number(8);
        ValueType<Long> wordType = ValueType.number(16);
        ValueType<Long> bitType = ValueType.number(1);
        int[] registers = engine.regs;

        debugging.register(Symbol.value("a", "Register A", byteType, () -> registers[REG_A]));
        debugging.register(Symbol.value("b", "Register B", byteType, () -> registers[REG_B]));
        debugging.register(Symbol.value("c", "Register C", byteType, () -> registers[REG_C]));
        debugging.register(Symbol.value("d", "Register D", byteType, () -> registers[REG_D]));
        debugging.register(Symbol.value("e", "Register E", byteType, () -> registers[REG_E]));
        debugging.register(Symbol.value("h", "Register H", byteType, () -> registers[REG_H]));
        debugging.register(Symbol.value("l", "Register L", byteType, () -> registers[REG_L]));
        debugging.register(Symbol.value("f", "Flags (S Z 0 AC 0 P 1 C)", byteType, () -> engine.flags & 0xFF));
        debugging.register(Symbol.value("bc", "Register pair BC", wordType,
                () -> registers[REG_B] << 8 | registers[REG_C]));
        debugging.register(Symbol.value("de", "Register pair DE", wordType,
                () -> registers[REG_D] << 8 | registers[REG_E]));
        debugging.register(Symbol.value("hl", "Register pair HL", wordType,
                () -> registers[REG_H] << 8 | registers[REG_L]));
        debugging.register(Symbol.value("psw", "Program status word (A and flags)", wordType,
                () -> registers[REG_A] << 8 | (engine.flags & 0xD7 | 2)));
        debugging.register(Symbol.value("sp", "Stack pointer", wordType, () -> engine.SP));
        debugging.register(Symbol.value("flag_s", "Sign flag", bitType, () -> flag(FLAG_S)));
        debugging.register(Symbol.value("flag_z", "Zero flag", bitType, () -> flag(FLAG_Z)));
        debugging.register(Symbol.value("flag_ac", "Auxiliary carry flag", bitType, () -> flag(FLAG_AC)));
        debugging.register(Symbol.value("flag_p", "Parity flag", bitType, () -> flag(FLAG_P)));
        debugging.register(Symbol.value("flag_c", "Carry flag", bitType, () -> flag(FLAG_C)));
        debugging.register(Symbol.value("inte", "Interrupts are enabled (INTE)", bitType, () -> engine.INTE ? 1 : 0));
        registerMemorySymbols(debugging, memory);

        // The status panel shows three registers in a row
        debugging.addStatusEntry("Registers", "B", "b");
        debugging.addStatusEntry("Registers", "C", "c");
        debugging.addStatusEntry("Registers", "BC", "bc");
        debugging.addStatusEntry("Registers", "D", "d");
        debugging.addStatusEntry("Registers", "E", "e");
        debugging.addStatusEntry("Registers", "DE", "de");
        debugging.addStatusEntry("Registers", "H", "h");
        debugging.addStatusEntry("Registers", "L", "l");
        debugging.addStatusEntry("Registers", "HL", "hl");
        debugging.addStatusEntry("Registers", "A", "a");
        debugging.addStatusEntry("Registers", "F", "f");
        debugging.addStatusEntry("Registers", "PC", "pc");
        debugging.addStatusEntry("Registers", "(HL)", "mem(hl)");
        debugging.addStatusEntry("Registers", "(SP)", "mem16(sp)");
        debugging.addStatusEntry("Registers", "SP", "sp");
        debugging.addStatusEntry("Flags", "S", "dec(flag_s)");
        debugging.addStatusEntry("Flags", "Z", "dec(flag_z)");
        debugging.addStatusEntry("Flags", "AC", "dec(flag_ac)");
        debugging.addStatusEntry("Flags", "P", "dec(flag_p)");
        debugging.addStatusEntry("Flags", "C", "dec(flag_c)");
        debugging.addStatusEntry("Interrupts", "INTE", "dec(inte)");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Frequency", "freq");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");
    }

    /**
     * Registers {@code mem16(address)}, and {@code mem(address)} if the memory did not register it already.
     *
     * @param debugging debugging
     * @param memory    memory
     */
    static void registerMemorySymbols(Debugging debugging, MemoryContext<Byte> memory) {
        List<ValueType<?>> address = List.of(ValueType.number(16));
        try {
            debugging.compile("mem(0)");
        } catch (ExpressionException e) {
            debugging.register(Symbol.function("mem", "Byte at the address", ValueType.number(8), address,
                    arguments -> peek(memory, (int) arguments.number(0))));
        }
        debugging.register(Symbol.function("mem16", "Word at the address (little endian)", ValueType.number(16), address,
                arguments -> {
                    int location = (int) arguments.number(0);
                    return peek(memory, location) | peek(memory, (location + 1) & 0xFFFF) << 8;
                }));
    }

    private static int peek(MemoryContext<Byte> memory, int address) {
        return memory.peek(address) & 0xFF;
    }

    private int flag(int mask) {
        return (engine.flags & mask) != 0 ? 1 : 0;
    }

    @Override
    protected RunState stepInternal() throws Exception {
        engine.setDataMemory(observedMemory);
        engine.runState = RunState.STATE_RUNNING;
        addCycles(panelBus.isCaptured() ? panelBus.step() : engine.step());
        return engine.runState;
    }

    // Adding cycles after every instruction makes a fast CPU much slower, so a fast CPU adds them after a batch of
    // instructions. A batch takes at most 0.25 ms (128 instructions of up to 18 cycles) then, and the clock does not check
    // the speed more often anyway. Reads are observed only in single steps, because the check slows the CPU down, too.
    @Override
    protected RunState runInternal() throws Exception {
        EmulatorEngine engine = this.engine;
        engine.setDataMemory(memory);
        engine.runState = RunState.STATE_RUNNING;
        RunState state;
        boolean canContinue;
        do {
            long cycles = 0;
            if (panelBus.isCaptured()) {
                cycles = panelBus.step();
                state = engine.runState;
                canContinue = state == RunState.STATE_RUNNING && canContinue(engine.PC);
            } else if (context.getTargetFrequencyKHz() >= BATCH_MIN_KHZ) {
                int count = BATCH_INSTRUCTIONS; // a constant count makes the loop faster
                do {
                    cycles += engine.step();
                    state = engine.runState;
                    canContinue = state == RunState.STATE_RUNNING && canContinue(engine.PC);
                } while (canContinue && --count > 0);
            } else {
                cycles = engine.step();
                state = engine.runState;
                canContinue = state == RunState.STATE_RUNNING && canContinue(engine.PC);
            }
            addCycles(cycles);
        } while (canContinue);
        return state;
    }

    @Override
    protected void resetInternal(int address) {
        engine.reset(address);
        panelBus.reset();
    }

    @Override
    protected int getInstructionLocation() {
        return engine.PC;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        engine.PC = address;
    }

    @Override
    public int getAddressSpaceSize() {
        return 0x10000;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
        context.detachAll();
    }

    public EmulatorEngine getEngine() {
        return engine;
    }

    PanelBus getPanelBus() {
        return panelBus;
    }

    Decoder getDecoder() {
        Decoder current = decoder;
        if (current == null) {
            throw new IllegalStateException("The CPU is not initialized");
        }
        return current;
    }

    void changeWhileStopped(Runnable change) {
        whileStopped(() -> {
            change.run();
            return null;
        });
    }

    void signalInterrupt(byte[] data) {
        engine.requestInterrupt(data);
    }

    int readPort(int port) {
        byte value = context.read(port);
        reportInput("port", port, value);
        return value & 0xFF;
    }

    void writePort(int port, byte value) {
        context.write(port, value);
        reportOutput("port", port, value);
    }

    void interruptAccepted(int opcode, int address) {
        if (opcode == OPCODE_CALL) {
            reportInterrupt("CALL " + Numbers.formatHex(address, 16));
        } else {
            reportInterrupt("RST " + ((opcode >>> 3) & 7));
        }
    }
}
