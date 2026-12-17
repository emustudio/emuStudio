/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.debugger.*;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;

final class MachineDebugging implements Debugging {
    private static final String[] WORDS = {"AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI"};
    private static final String[] SEGMENTS = {"ES", "CS", "SS", "DS"};

    private final EmulatorEngine cpu;
    private final MemoryContext<Byte> memory;
    private final Decoder decoder;
    private final String model;
    private final PackedCapture capture;
    private final DebuggingSupport support;
    private int address;
    private DecodedInstruction instruction;
    private boolean tracking;

    MachineDebugging(EmulatorEngine cpu, MemoryContext<Byte> memory, Decoder decoder, String model) {
        this.cpu = cpu;
        this.memory = memory;
        this.decoder = decoder;
        this.model = model;
        capture = new PackedCapture(model, PackedStep.AccessFormat.WIDE_BYTE);
        for (int i = 0; i < WORDS.length; i++) {
            int register = i;
            capture.register(WORDS[i], 2, () -> cpu.general[register]);
        }
        for (int i = 0; i < SEGMENTS.length; i++) {
            int register = i;
            capture.register(SEGMENTS[i], 2, () -> cpu.segments[register]);
        }
        capture.register("IP", 2, () -> cpu.ip);
        capture.register("FLAGS", 2, () -> cpu.flags);
        capture.register("PC", 4, cpu::address);
        support = new DebuggingSupport(() -> {
        }, capture::before, () -> capture.after(instruction, address),
                active -> {
                });
    }

    private static int location(List<Object> args) {
        if (args.size() != 1 || !(args.get(0) instanceof Number)) {
            throw new IllegalArgumentException("Expected one numeric address");
        }
        long value = ((Number) args.get(0)).longValue();
        if (value < 0 || value > EmulatorEngine.ADDRESS_MASK)
            throw new IllegalArgumentException("Outside 20-bit memory");
        return (int) value;
    }

    boolean active() {
        return support.isActive();
    }

    boolean begin() {
        capture.clearAccesses();
        address = cpu.address();
        try {
            instruction = decoder.decode(address);
        } catch (InvalidInstructionException | RuntimeException invalid) {
            instruction = null;
        }
        if (!support.begin()) return false;
        tracking = support.requiresAccesses();
        return true;
    }

    boolean end(boolean completed) {
        tracking = false;
        if (!completed) instruction = null;
        return support.end(completed, Optional.ofNullable(instruction), OptionalInt.of(cpu.address()));
    }

    void access(int address, int value, boolean write) {
        if (tracking) capture.access(address, value, write);
    }

    @Override
    public Expression compile(String source) {
        return ExpressionParser.parse(source, name -> {
            Supplier<Object> value = capture.binding(name.toUpperCase(Locale.ROOT));
            if (value == null) throw new IllegalArgumentException("Unknown " + model + " value " + name);
            return value;
        }, name -> {
            if ("read".equalsIgnoreCase(name) || "write".equalsIgnoreCase(name)) {
                return args -> capture.accessed(location(args), "write".equalsIgnoreCase(name));
            }
            var function = ByteMemoryExpressions.resolve(name, model, memory, MachineDebugging::location);
            if (function == null) throw new IllegalArgumentException("Unknown " + model + " function " + name);
            return function;
        });
    }

    @Override
    public String getExpressionsHelp() {
        return "AX CX DX BX SP BP SI DI ES CS SS DS IP FLAGS PC\n"
                + "PC is the physical address of the next instruction.\n\n"
                + ByteMemoryExpressions.help() + "\nread[address], write[address]\n\n" + ExpressionParser.syntaxHelp();
    }

    @Override
    public AutoCloseable observe(Observer observer, Capture detail) {
        return support.observe(observer, detail);
    }
}
