/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.Numbers.Strategy;
import net.emustudio.emulib.plugin.cpu.AccurateFrequencyRunner;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

public class EmulatorEngine {
    public final static double INSTRUCTION_TIME_MS = 1.44;
    public final static double INSTRUCTIONS_PER_SECOND = 1.0 / (INSTRUCTION_TIME_MS / 1000.0);
    final static int LINE_MASK = 0b11111000;
    private final static int INSTRUCTION_CYCLES = 100; // artificial number
    public final static double FREQUENCY_KHZ = (INSTRUCTIONS_PER_SECOND / 1000.0) * INSTRUCTION_CYCLES;
    private final static Logger LOGGER = LoggerFactory.getLogger(EmulatorEngine.class);
    private static final Method[] DISPATCH_TABLE = new Method[8];

    static {
        try {
            DISPATCH_TABLE[0] = EmulatorEngine.class.getDeclaredMethod("op_jmp", int.class);
            DISPATCH_TABLE[1] = EmulatorEngine.class.getDeclaredMethod("op_sub", int.class);
            DISPATCH_TABLE[2] = EmulatorEngine.class.getDeclaredMethod("op_ldn", int.class);
            DISPATCH_TABLE[3] = EmulatorEngine.class.getDeclaredMethod("op_cmp", int.class);
            DISPATCH_TABLE[4] = EmulatorEngine.class.getDeclaredMethod("op_jpr", int.class);
            DISPATCH_TABLE[6] = EmulatorEngine.class.getDeclaredMethod("op_sto", int.class);
            DISPATCH_TABLE[7] = EmulatorEngine.class.getDeclaredMethod("op_stp", int.class);
        } catch (NoSuchMethodException e) {
            LOGGER.error("Could not set up dispatch table. The emulator won't work correctly", e);
        }
    }

    public final AtomicInteger Acc = new AtomicInteger();
    public final AtomicInteger CI = new AtomicInteger();
    public final DebuggingSupport debugger;
    private final AccurateFrequencyRunner preciseRunner = new AccurateFrequencyRunner();
    private MemoryContext<Byte> memory;

    EmulatorEngine(MemoryContext<Byte> memory) {
        this.memory = Objects.requireNonNull(memory);
        debugger = new DebuggingSupport("SSEM", StepView.AccessFormat.BYTE,
                new DecoderImpl(DebuggingSupport.readOnly(memory, at -> at)));
        debugger.register("PC", 4, () -> Integer.toUnsignedLong(CI.get() + 4));
        debugger.register("CI", 4, () -> Integer.toUnsignedLong(CI.get()));
        debugger.register("ACC", 4, () -> Integer.toUnsignedLong(Acc.get()));
        debugger.setDescription(String.join("\n",
                "Manchester Baby (SSEM)",
                "",
                "Values: PC (byte address of next instruction),",
                "CI (control instruction), ACC (accumulator).",
                "Example: line[operand[PC / 4]]",
                "CRT order displays bit 0 first, like the SSEM CRT."));
        debugger.addFunction("line",
                "line[number]           Read a signed 32-bit SSEM word by line number (0–31).",
                args -> Integer.reverse(readWord(memory, lineAddress(memory, args))));
        debugger.addFunction("operand",
                "operand[number]        Read the operand line encoded in instruction line number.",
                args -> operandLine(memory.peek(lineAddress(memory, args))));
        debugger.addMemoryFunctions(memory);
        debugger.setValueFormatter(EmulatorEngine::formatWord);
        MemoryContext<Byte> instrumented = debugger.instrument(memory);
        debugger.onActivityChanged(active -> this.memory = active ? instrumented : memory);
    }

    private static int lineAddress(MemoryContext<Byte> memory, List<Object> args) {
        int line = DebuggingSupport.location(args);
        if (line >= memory.getSize() / Integer.BYTES) {
            throw new IllegalArgumentException("Line number outside SSEM memory");
        }
        return line * Integer.BYTES;
    }

    private static int readWord(MemoryContext<Byte> memory, int address) {
        int word = 0;
        for (int i = 0; i < Integer.BYTES; i++) {
            word = (word << 8) | (memory.peek(address + i) & 0xFF);
        }
        return word;
    }

    private static Debugging.Value formatWord(Debugging.Value value) {
        if (value.formats.isEmpty()) return value;
        long number = Long.parseLong(value.text);
        if (number < Integer.MIN_VALUE || number > 0xFFFF_FFFFL) return value;

        int word = (int) number;
        List<Debugging.Value.Format> formats = new ArrayList<>();
        for (Debugging.Value.Format format : value.formats) {
            switch (format.label) {
                case "Hexadecimal":
                    formats.add(new Debugging.Value.Format(format.label, String.format(Locale.ROOT, "0x%08X", word)));
                    break;
                case "Binary":
                    formats.add(new Debugging.Value.Format(format.label, Numbers.formatBinary(word, Integer.SIZE, 4)));
                    break;
                default:
                    formats.add(format);
            }
        }
        formats.add(new Debugging.Value.Format("Octal", "0o" + Integer.toOctalString(word)));
        formats.add(new Debugging.Value.Format("CRT order", Numbers.formatBinary(Integer.reverse(word), Integer.SIZE, 4)));
        return new Debugging.Value(value.text, formats, value.changed);
    }

    static int operandLine(byte firstByte) {
        return Numbers.reverseBits(firstByte & LINE_MASK, 8);
    }

    void reset(int startingPos) {
        Acc.set(0);
        CI.set(startingPos);
    }

    CPU.RunState step() {
        if (!debugger.begin(CI.get() + 4)) return CPU.RunState.STATE_STOPPED_BREAK;
        boolean completed = false;
        CPU.RunState result;
        boolean stop;
        try {
            result = stepInstruction();
            completed = result != CPU.RunState.STATE_STOPPED_BAD_INSTR
                    && result != CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
        } finally {
            stop = debugger.end(completed, CI.get() + 4);
        }
        return stop && result == CPU.RunState.STATE_RUNNING ? CPU.RunState.STATE_STOPPED_BREAK : result;
    }

    private CPU.RunState stepInstruction() {
        try {
            Byte[] instruction = memory.read(CI.addAndGet(4), 4);
            if (instruction.length != 4) throw new IndexOutOfBoundsException("Truncated instruction");
            int lineAddress = operandLine(instruction[0]) * 4;
            int opcode = instruction[1] & 7;

            Method instr = DISPATCH_TABLE[opcode];
            if (instr == null) {
                return CPU.RunState.STATE_STOPPED_BAD_INSTR;
            }
            return (CPU.RunState) instr.invoke(this, lineAddress);

        } catch (InvocationTargetException | IllegalAccessException e) {
            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }
    }

    private CPU.RunState op_jmp(int lineAddress) {
        int oldCi = CI.get() - 4;
        int newLineAddress = readLineAddress(lineAddress);
        CI.set(newLineAddress);
        if (newLineAddress == oldCi) {
            // endless loop detected;
            return CPU.RunState.STATE_STOPPED_BREAK;
        }
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_jpr(int lineAddress) {
        CI.addAndGet(readInt(lineAddress) * 4);
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_ldn(int lineAddress) {
        Acc.set(-readInt(lineAddress));
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_sto(int lineAddress) {
        writeInt(lineAddress, Acc.get());
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_sub(int lineAddress) {
        Acc.addAndGet(-readInt(lineAddress));
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_cmp(int lineAddress) {
        if (Acc.get() < 0) {
            CI.addAndGet(4);
        }
        return CPU.RunState.STATE_RUNNING;
    }

    private CPU.RunState op_stp(int lineAddress) {
        return CPU.RunState.STATE_STOPPED_NORMAL;
    }

    private int readLineAddress(int lineAddress) {
        return 4 * operandLine(memory.read(lineAddress));
    }

    private int readInt(int line) {
        Byte[] word = memory.read(line, 4);
        return Numbers.readInt(word, Strategy.REVERSE_BITS);
    }

    private void writeInt(int lineAddress, int value) {
        Byte[] word = new Byte[4];
        Numbers.writeInt(value, word, Strategy.REVERSE_BITS);
        memory.write(lineAddress, word);
    }

    CPU.RunState run() {
        // 1 instruction takes 1.44 ms (~700 instructions per second)
        // frequency = 1 / (INSTRUCTION_TIME_MS / 1000) = 694.44 Hz = 0.69444 kHz
        // We need integer number of kHZ here, so we need to adjust number of instruction cycles to be > 1.
        // Let's say 1 instruction = 100 cycles.
        // Then, frequency = 100 * 694.44 Hz = 69444 Hz = 69.444 kHz

        return preciseRunner.run(
                () -> FREQUENCY_KHZ,
                () -> {
                    try {
                        preciseRunner.addExecutedCycles(INSTRUCTION_CYCLES);
                        return step();
                    } catch (IndexOutOfBoundsException e) {
                        LOGGER.error("Unexpected error", e);
                        return CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
                    } catch (IllegalArgumentException e) {
                        LOGGER.debug("Unexpected error", e);
                        if (e.getCause() != null && e.getCause() instanceof IndexOutOfBoundsException) {
                            return CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
                        } else {
                            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
                        }
                    } catch (Throwable e) {
                        LOGGER.error("Unexpected error", e);
                        return CPU.RunState.STATE_STOPPED_BAD_INSTR;
                    }
                }
        );
    }
}
