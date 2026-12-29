/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * CPU of the SSEM (Small-Scale Experimental Machine, "Baby").
 * <p>
 * The memory has 32 lines of 32 bits; a line has 4 memory cells, and bit 0 of a word is the bit 7 of its first cell.
 * Before each instruction, CI (the control instruction register) moves to the next line, and the instruction is read from
 * there to PI (the present instruction register). The bits 0-4 of an instruction are the line S of the operand, and the
 * bits 13-15 are the function:
 * <ul>
 *     <li>0 JMP: CI = (S)</li>
 *     <li>1 JRP: CI = CI + (S)</li>
 *     <li>2 LDN: A = -(S)</li>
 *     <li>3 STO: (S) = A</li>
 *     <li>4 SUB: A = A - (S)</li>
 *     <li>6 CMP: skip the next instruction if A &lt; 0</li>
 *     <li>7 STP: stop</li>
 * </ul>
 * A jump to the same instruction would never end, so the CPU stops at it as at a breakpoint.
 * <p>
 * In automation, the accumulator, CI and the memory are written to a file after the program ends.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    private static final Logger LOGGER = LoggerFactory.getLogger(CpuImpl.class);
    static final String OUTPUT_FILE = "output_file";
    private static final Path DEFAULT_OUTPUT_FILE = Path.of("ssem.out");

    static final int LINES = 32;
    static final int LINE_MASK = LINES - 1;
    static final int CYCLES_PER_INSTRUCTION = 4;

    private static final int FUNCTION_JMP = 0;
    private static final int FUNCTION_JRP = 1;
    private static final int FUNCTION_LDN = 2;
    private static final int FUNCTION_STO = 3;
    private static final int FUNCTION_SUB = 4;
    private static final int FUNCTION_CMP = 6;
    private static final int FUNCTION_STP = 7;

    // Written only by the emulation thread, or while the CPU is not running; symbols read them from any thread
    private volatile int a;
    private volatile int ci = LINE_MASK;
    private volatile int pi;

    private MemoryContext<Byte> memory;
    private MemoryContext<Byte> dataMemory; // the same memory, but it reports reads
    private volatile Decoder decoder;

    private final RunStateListener runStateListener = this::runStateChanged;
    private volatile boolean programRan;

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CPUContext.class, new Context());
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        dataMemory = observeReads(memory);
        decoder = new DecoderImpl(memory);

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("acc", "Accumulator (A)", ValueType.signed(32), () -> a));
        debugging.register(Symbol.value("ci", "Control instruction (CI), the line of the current instruction",
                ValueType.number(5), () -> ci));
        debugging.register(Symbol.value("pi", "Present instruction (PI)", ValueType.number(32), () -> pi));
        debugging.register(Symbol.function("line", "Number in a line of the memory", ValueType.signed(32),
                List.of(ValueType.number(5)), arguments -> peekLine((int) arguments.number(0))));

        debugging.clearDebugColumns();
        for (Map.Entry<String, String> column : Debugging.DEFAULT_DEBUG_COLUMNS) {
            debugging.addDebugColumn(column.getKey(), column.getValue());
            if (column.getKey().equals("Address")) {
                debugging.addDebugColumn("Line", "dec(addr / 4)");
            }
        }

        debugging.addStatusEntry("Registers", "A", "sdec(acc, 32)");
        debugging.addStatusEntry("Registers", "A (hex)", "hex(acc, 32)");
        debugging.addStatusEntry("Registers", "A (bin)", "bin(acc, 32)");
        debugging.addStatusEntry("Registers", "CI", "dec(ci)");
        debugging.addStatusEntry("Registers", "CI (bin)", "bin(ci, 5)");
        debugging.addStatusEntry("Registers", "PI", "hex(pi, 32)");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Frequency", "freq");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");

        if (applicationApi.getRunMode().isAutomation()) {
            applicationApi.getMachineControl().addRunStateListener(runStateListener);
        }
    }

    @Override
    protected RunState stepInternal() {
        int current = (ci + 1) & LINE_MASK;
        ci = current;
        int instruction = readLine(memory, current);
        pi = instruction;
        addCycles(CYCLES_PER_INSTRUCTION);

        int line = instruction & LINE_MASK;
        switch ((instruction >>> 13) & 7) {
            case FUNCTION_JMP:
                return jump(current, readLine(dataMemory, line));
            case FUNCTION_JRP:
                return jump(current, current + readLine(dataMemory, line));
            case FUNCTION_LDN:
                a = -readLine(dataMemory, line);
                return RunState.STATE_RUNNING;
            case FUNCTION_STO:
                writeLine(line, a);
                return RunState.STATE_RUNNING;
            case FUNCTION_SUB:
                a -= readLine(dataMemory, line);
                return RunState.STATE_RUNNING;
            case FUNCTION_CMP:
                if (a < 0) {
                    ci = (current + 1) & LINE_MASK;
                }
                return RunState.STATE_RUNNING;
            case FUNCTION_STP:
                return RunState.STATE_STOPPED_NORMAL;
            default:
                return RunState.STATE_STOPPED_BAD_INSTR;
        }
    }

    private RunState jump(int current, int target) {
        ci = target & LINE_MASK;
        return ((ci + 1) & LINE_MASK) == current ? RunState.STATE_STOPPED_BREAK : RunState.STATE_RUNNING;
    }

    @Override
    protected void resetInternal(int address) {
        a = 0;
        pi = 0;
        setInstructionLocationInternal(address);
    }

    @Override
    protected int getInstructionLocation() {
        return ((ci + 1) & LINE_MASK) * 4;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        ci = (address / 4 - 1) & LINE_MASK;
    }

    @Override
    public int getAddressSpaceSize() {
        return LINES * 4;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
        if (applicationApi.getRunMode().isAutomation()) {
            applicationApi.getMachineControl().removeRunStateListener(runStateListener);
            Path outputFile = settings.getPath(OUTPUT_FILE).orElse(DEFAULT_OUTPUT_FILE);
            if (programRan && !outputFile.toString().isBlank()) {
                writeOutput(outputFile);
            }
        }
    }

    private void runStateChanged(RunState state) {
        if (state == RunState.STATE_RUNNING) {
            programRan = true;
        }
    }

    private void writeOutput(Path file) {
        StringBuilder text = new StringBuilder()
                .append("ACC=0x").append(Integer.toHexString(a)).append('\n')
                .append("CI=0x").append(Integer.toHexString(ci)).append("\n\n")
                .append("   L L L L L 5 6 7 8 9 0 1 2 I I I 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1\n");
        for (int line = 0; line < LINES; line++) {
            int word = peekLine(line);
            text.append(String.format("%02d ", line));
            for (int bit = 0; bit < Integer.SIZE; bit++) {
                text.append((word >>> bit & 1) == 1 ? "* " : "  ");
            }
            text.append('\n');
        }
        try {
            Files.writeString(file, text);
        } catch (IOException e) {
            LOGGER.error("Cannot write the state of the computer to {}", file, e);
        }
    }

    int getAccumulator() {
        return a;
    }

    void setAccumulator(int value) {
        whileStopped(() -> {
            a = value;
            return null;
        });
    }

    private static int readLine(MemoryContext<Byte> memory, int line) {
        return Numbers.readInt(memory.read(line * 4, 4), Numbers.Strategy.REVERSE_BITS);
    }

    private int peekLine(int line) {
        Byte[] word = new Byte[4];
        for (int i = 0; i < word.length; i++) {
            word[i] = memory.peek(line * 4 + i);
        }
        return Numbers.readInt(word, Numbers.Strategy.REVERSE_BITS);
    }

    private void writeLine(int line, int value) {
        Byte[] word = new Byte[4];
        Numbers.writeInt(value, word, Numbers.Strategy.REVERSE_BITS);
        memory.write(line * 4, word);
    }

    private final class Context extends AbstractCPUContext {
        Context() {
            super(CpuImpl.this);
        }

        @Override
        public Decoder getDecoder() {
            Decoder current = decoder;
            if (current == null) {
                throw new IllegalStateException("The CPU is not initialized");
            }
            return current;
        }
    }
}
