/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.cpu.zilogZ80;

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
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.jcip.annotations.ThreadSafe;

import java.util.List;

import static net.emustudio.plugins.cpu.zilogZ80.EmulatorEngine.*;

/**
 * Zilog Z80 CPU.
 * <p>
 * Registers are plain fields of the {@link EmulatorEngine}, changed only by the emulation thread. Symbols read them from
 * other threads; the values are current when the CPU is stopped.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    private final ContextZ80Impl context = new ContextZ80Impl(this);
    private final EmulatorEngine engine = new EmulatorEngine(this);

    private volatile Decoder decoder;

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        ContextPool contextPool = applicationApi.getContextPool();
        contextPool.register(CPUContext.class, context);
        contextPool.register(Context8080.class, context);
        contextPool.register(ContextZ80.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        MemoryContext<Byte> memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        engine.setMemory(memory);
        decoder = new DecoderImpl(memory);
        registerSymbols(applicationApi.getDebugging(), memory);
    }

    private void registerSymbols(Debugging debugging, MemoryContext<Byte> memory) {
        ValueType<Long> byteType = ValueType.number(8);
        ValueType<Long> wordType = ValueType.number(16);
        ValueType<Long> bitType = ValueType.number(1);
        int[] registers = engine.regs;
        int[] registers2 = engine.regs2;

        debugging.register(Symbol.value("a", "Register A", byteType, () -> registers[REG_A]));
        debugging.register(Symbol.value("f", "Flags (S Z Y H X P/V N C)", byteType, () -> engine.flags & 0xFF));
        debugging.register(Symbol.value("b", "Register B", byteType, () -> registers[REG_B]));
        debugging.register(Symbol.value("c", "Register C", byteType, () -> registers[REG_C]));
        debugging.register(Symbol.value("d", "Register D", byteType, () -> registers[REG_D]));
        debugging.register(Symbol.value("e", "Register E", byteType, () -> registers[REG_E]));
        debugging.register(Symbol.value("h", "Register H", byteType, () -> registers[REG_H]));
        debugging.register(Symbol.value("l", "Register L", byteType, () -> registers[REG_L]));
        debugging.register(Symbol.value("af", "Register pair AF", wordType,
                () -> registers[REG_A] << 8 | (engine.flags & 0xFF)));
        debugging.register(Symbol.value("bc", "Register pair BC", wordType, () -> pair(registers, REG_B, REG_C)));
        debugging.register(Symbol.value("de", "Register pair DE", wordType, () -> pair(registers, REG_D, REG_E)));
        debugging.register(Symbol.value("hl", "Register pair HL", wordType, () -> pair(registers, REG_H, REG_L)));
        debugging.register(Symbol.value("af_", "Register pair AF'", wordType,
                () -> registers2[REG_A] << 8 | (engine.flags2 & 0xFF)));
        debugging.register(Symbol.value("bc_", "Register pair BC'", wordType, () -> pair(registers2, REG_B, REG_C)));
        debugging.register(Symbol.value("de_", "Register pair DE'", wordType, () -> pair(registers2, REG_D, REG_E)));
        debugging.register(Symbol.value("hl_", "Register pair HL'", wordType, () -> pair(registers2, REG_H, REG_L)));
        debugging.register(Symbol.value("ix", "Index register IX", wordType, () -> engine.IX));
        debugging.register(Symbol.value("iy", "Index register IY", wordType, () -> engine.IY));
        debugging.register(Symbol.value("sp", "Stack pointer", wordType, () -> engine.SP));
        debugging.register(Symbol.value("i", "Interrupt vector register I", byteType, () -> engine.I));
        debugging.register(Symbol.value("r", "Memory refresh register R", byteType, () -> engine.R));
        debugging.register(Symbol.value("flag_s", "Sign flag", bitType, () -> flag(FLAG_S)));
        debugging.register(Symbol.value("flag_z", "Zero flag", bitType, () -> flag(FLAG_Z)));
        debugging.register(Symbol.value("flag_h", "Half carry flag", bitType, () -> flag(FLAG_H)));
        debugging.register(Symbol.value("flag_pv", "Parity / overflow flag", bitType, () -> flag(FLAG_PV)));
        debugging.register(Symbol.value("flag_n", "Add / subtract flag", bitType, () -> flag(FLAG_N)));
        debugging.register(Symbol.value("flag_c", "Carry flag", bitType, () -> flag(FLAG_C)));
        debugging.register(Symbol.value("iff1", "Interrupts are enabled (IFF1)", bitType, () -> engine.IFF[0] ? 1 : 0));
        debugging.register(Symbol.value("iff2", "Copy of IFF1 during a non-maskable interrupt (IFF2)", bitType,
                () -> engine.IFF[1] ? 1 : 0));
        debugging.register(Symbol.value("im", "Interrupt mode", ValueType.number(2), () -> engine.interruptMode));
        registerMemorySymbols(debugging, memory);

        debugging.addStatusEntry("Registers", "AF", "af");
        debugging.addStatusEntry("Registers", "BC", "bc");
        debugging.addStatusEntry("Registers", "DE", "de");
        debugging.addStatusEntry("Registers", "HL", "hl");
        debugging.addStatusEntry("Registers", "IX", "ix");
        debugging.addStatusEntry("Registers", "IY", "iy");
        debugging.addStatusEntry("Registers", "SP", "sp");
        debugging.addStatusEntry("Registers", "PC", "pc");
        debugging.addStatusEntry("Registers", "I", "i");
        debugging.addStatusEntry("Registers", "R", "r");
        debugging.addStatusEntry("Registers", "(HL)", "mem(hl)");
        debugging.addStatusEntry("Registers", "(SP)", "mem16(sp)");
        debugging.addStatusEntry("Alternate registers", "AF'", "af_");
        debugging.addStatusEntry("Alternate registers", "BC'", "bc_");
        debugging.addStatusEntry("Alternate registers", "DE'", "de_");
        debugging.addStatusEntry("Alternate registers", "HL'", "hl_");
        debugging.addStatusEntry("Flags", "S", "dec(flag_s)");
        debugging.addStatusEntry("Flags", "Z", "dec(flag_z)");
        debugging.addStatusEntry("Flags", "H", "dec(flag_h)");
        debugging.addStatusEntry("Flags", "P/V", "dec(flag_pv)");
        debugging.addStatusEntry("Flags", "N", "dec(flag_n)");
        debugging.addStatusEntry("Flags", "C", "dec(flag_c)");
        debugging.addStatusEntry("Interrupts", "IFF1", "dec(iff1)");
        debugging.addStatusEntry("Interrupts", "IFF2", "dec(iff2)");
        debugging.addStatusEntry("Interrupts", "IM", "dec(im)");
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
    private static void registerMemorySymbols(Debugging debugging, MemoryContext<Byte> memory) {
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

    private static int pair(int[] registers, int high, int low) {
        return registers[high] << 8 | registers[low];
    }

    private int flag(int mask) {
        return (engine.flags & mask) != 0 ? 1 : 0;
    }

    @Override
    protected RunState stepInternal() throws Exception {
        addCycles(engine.step());
        return engine.runState;
    }

    @Override
    protected void resetInternal(int address) {
        engine.reset(address);
    }

    @Override
    protected int getInstructionLocation() {
        return engine.PC;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        engine.setPC(address);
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

    Decoder getDecoder() {
        Decoder current = decoder;
        if (current == null) {
            throw new IllegalStateException("The CPU is not initialized");
        }
        return current;
    }

    void signalInterrupt(byte[] data) {
        engine.requestInterrupt(data);
    }

    void signalNonMaskableInterrupt() {
        engine.requestNonMaskableInterrupt();
    }

    int readPort(int port) {
        int address = port & 0xFF;
        byte value = context.read(address);
        reportInput("port", address, value);
        return value & 0xFF;
    }

    void writePort(int port, byte value) {
        int address = port & 0xFF;
        context.write(address, value);
        reportOutput("port", address, value);
    }

    void interruptAccepted(String description) {
        reportInterrupt(description);
    }
}
