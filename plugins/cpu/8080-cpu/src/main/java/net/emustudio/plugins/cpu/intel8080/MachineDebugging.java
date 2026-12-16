/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.debugger.*;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.lang.reflect.Array;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Machine-local expression and capture adapter. Never exposes machine data to the host.
 */
public final class MachineDebugging implements Debugging {
    private final String machine;
    private final MemoryContext<?> memory;
    private final Decoder disassembler;
    private final PackedCapture packed;
    private final DebuggingSupport support;
    private String interruptSummary, interruptEncoding;
    private DecodedInstruction instruction;
    private int address;
    private boolean inStep;
    private Consumer<Boolean> activityChanged = active -> {
    };

    MachineDebugging(String machine, MemoryContext<?> memory, Decoder disassembler) {
        this.machine = machine;
        this.memory = memory;
        this.disassembler = disassembler;
        packed = new PackedCapture(machine, PackedStep.AccessFormat.BYTE);
        support = new DebuggingSupport(this::captureInstruction, packed::before, this::captureAfter, active -> activityChanged.accept(active));
    }

    static int location(List<Object> args) {
        if (args.size() != 1 || !(args.get(0) instanceof Number))
            throw new IllegalArgumentException("Expected one numeric location");
        long value = ((Number) args.get(0)).longValue();
        if (value < 0 || value > Integer.MAX_VALUE) throw new IllegalArgumentException("Location outside machine");
        return (int) value;
    }

    public static <T> MemoryContext<T> inspectionMemory(MemoryContext<T> memory) {
        return new AbstractMemoryContext<T>() {
            @Override
            public String getName() {
                return memory.getName();
            }

            @Override
            public T read(int at) {
                return memory.peek(at & 0xFFFF);
            }

            @Override
            @SuppressWarnings("unchecked")
            public T[] read(int at, int count) {
                if (count < 0) throw new IndexOutOfBoundsException("Negative count");
                int size = count;
                T[] cells = (T[]) Array.newInstance(memory.getCellTypeClass(), size);
                for (int i = 0; i < size; i++) cells[i] = read(at + i);
                return cells;
            }

            @Override
            public int getSize() {
                return memory.getSize();
            }

            @Override
            public Class<T> getCellTypeClass() {
                return memory.getCellTypeClass();
            }

            @Override
            public void write(int at, T value) {
                throw new UnsupportedOperationException("Read-only inspection");
            }

            @Override
            public void write(int at, T[] value, int count) {
                throw new UnsupportedOperationException("Read-only inspection");
            }

            @Override
            public void clear() {
                throw new UnsupportedOperationException("Read-only inspection");
            }
        };
    }

    public void register(String name, LongSupplier read) {
        register(name, 8, read);
    }

    void register(String name, int width, LongSupplier read) {
        packed.register(name, width, read);
    }

    void registerPair(String name, String high, String low) {
        packed.registerPair(name, high, low);
    }

    public void onActivityChanged(Consumer<Boolean> callback) {
        activityChanged = callback;
    }

    public boolean isActive() {
        return support.isActive();
    }

    public boolean requiresAccesses() {
        return support.requiresAccesses();
    }

    @Override
    public AutoCloseable observe(Observer observer, Capture capture) {
        return support.observe(observer, capture);
    }

    public boolean begin(int pc) {
        address = pc;
        packed.clearAccesses();
        interruptSummary = null;
        inStep = support.begin();
        return inStep;
    }

    public boolean end(boolean completed, int nextAddress) {
        inStep = false;
        return support.end(completed, Optional.ofNullable(instruction), OptionalInt.of(nextAddress));
    }

    public void access(int at, int value, boolean write) {
        if (inStep && support.requiresAccesses()) packed.access(at, value, write);
    }

    public void describeInterrupt(String text, String bytes) {
        instruction = null;
        interruptSummary = text;
        interruptEncoding = bytes;
    }

    @Override
    public Expression compile(String source) {
        return ExpressionParser.parse(source, this::binding, this::function);
    }

    @Override
    public String getExpressionsHelp() {
        return String.join("\n",
                "Intel 8080",
                "",
                "Registers: A, B, C, D, E, H, L, F, BC, DE, HL, PC, SP, INTE.",
                "Example: mem[HL]",
                "",
                "reg(\"name\") returns a named value. Names are case-insensitive.",
                "",
                ByteMemoryExpressions.help(),
                "read[address]          Was this address read by the tracked instruction?",
                "write[address]         Was this address written by the tracked instruction?",
                "",
                "",
                ExpressionParser.syntaxHelp());
    }

    private Function<List<Object>, Object> function(String name) {
        String fn = name.toLowerCase(Locale.ROOT);
        if (fn.equals("reg")) return args -> {
            if (args.size() != 1) throw new IllegalArgumentException("reg expects one value");
            Object value = args.get(0);
            return value instanceof String ? binding((String) value).get() : value;
        };
        if (fn.equals("read") || fn.equals("write")) return args -> {
            int at = location(args);
            return packed.accessed(at, fn.equals("write"));
        };
        Function<List<Object>, Object> memoryFunction =
                ByteMemoryExpressions.resolve(name, machine, memory, MachineDebugging::location);
        if (memoryFunction == null)
            throw new IllegalArgumentException("Unknown " + machine + " function: " + name);
        return memoryFunction;
    }

    private Supplier<Object> binding(String name) {
        Supplier<Object> binding = packed.binding(name.toUpperCase(Locale.ROOT));
        if (binding == null) throw new IllegalArgumentException("Unknown " + machine + " value: " + name);
        return binding;
    }

    private void captureInstruction() {
        try {
            instruction = disassembler.decode(address);
        } catch (InvalidInstructionException | RuntimeException failure) {
            instruction = null;
        }
    }

    private StepView captureAfter() {
        return interruptSummary == null ? packed.after(instruction, address)
                : packed.after(address, false, interruptSummary, interruptEncoding);
    }

    @SuppressWarnings("unchecked")
    public MemoryContext<Byte> instrumentedMemory() {
        MemoryContext<Byte> source = (MemoryContext<Byte>) memory;
        return new MemoryContext<Byte>() {
            @Override
            public String getName() {
                return source.getName();
            }

            @Override
            public Byte read(int at) {
                Byte value = source.read(at);
                access(at, value & 255, false);
                return value;
            }

            @Override
            public Byte peek(int at) {
                return source.peek(at);
            }

            @Override
            public Byte[] read(int at, int count) {
                Byte[] values = source.read(at, count);
                for (int i = 0; i < values.length; i++) access(at + i, values[i] & 255, false);
                return values;
            }

            @Override
            public void write(int at, Byte value) {
                source.write(at, value);
                access(at, value & 255, true);
            }

            @Override
            public void write(int at, Byte[] values, int count) {
                source.write(at, values, count);
                for (int i = 0; i < count; i++) access(at + i, values[i] & 255, true);
            }

            @Override
            public Class<Byte> getCellTypeClass() {
                return source.getCellTypeClass();
            }

            @Override
            public int getSize() {
                return source.getSize();
            }

            @Override
            public void clear() {
                source.clear();
            }

            @Override
            public void addMemoryListener(MemoryListener listener) {
                source.addMemoryListener(listener);
            }

            @Override
            public void removeMemoryListener(MemoryListener listener) {
                source.removeMemoryListener(listener);
            }

            @Override
            public void setMemoryNotificationsEnabled(boolean enabled) {
                source.setMemoryNotificationsEnabled(enabled);
            }

            @Override
            public boolean areMemoryNotificationsEnabled() {
                return source.areMemoryNotificationsEnabled();
            }
        };
    }

}
