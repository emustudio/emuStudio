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
package net.emustudio.plugins.cpu.ram;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamValue;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Map;

/**
 * CPU of the RAM (random access machine).
 * <p>
 * The program is in the memory, one instruction per cell. The registers are the cells of the tape with the ID
 * {@value #STORAGE}; R0 is the accumulator. READ reads the tape {@value #INPUT}, WRITE writes the tape {@value #OUTPUT}.
 * A register holds a number or a text; an empty register counts as 0.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    static final String STORAGE = "storage";
    static final String INPUT = "input";
    static final String OUTPUT = "output";

    // Written only by the emulation thread, or while the CPU is not running
    private volatile int ip;

    private RamMemoryContext memory;
    private AbstractTapeContext storage;
    private AbstractTapeContext input;
    private AbstractTapeContext output;
    private volatile Decoder decoder;

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CPUContext.class, new Context());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ContextPool pool = applicationApi.getContextPool();
        memory = pool.getOrThrow(RamMemoryContext.class);
        storage = pool.getOrThrow(AbstractTapeContext.class, STORAGE);
        input = pool.getOrThrow(AbstractTapeContext.class, INPUT);
        output = pool.getOrThrow(AbstractTapeContext.class, OUTPUT);
        if (storage == input || storage == output || input == output) {
            throw new PluginInitializationException("The RAM CPU needs three different tapes");
        }
        configureTape(storage, "Registers", true, false, true);
        configureTape(input, "Input tape", false, true, true);
        configureTape(output, "Output tape", true, true, false);
        decoder = new DecoderImpl(memory);

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("acc", "Accumulator (R0)", ValueType.TEXT, () -> peekRegister(0)));
        debugging.register(Symbol.function("r", "Register", ValueType.TEXT, List.of(ValueType.number(31)),
                arguments -> peekRegister((int) arguments.number(0))));

        debugging.clearDebugColumns();
        for (Map.Entry<String, String> column : Debugging.DEFAULT_DEBUG_COLUMNS) {
            if (column.getKey().equals("Address")) {
                debugging.addDebugColumn(column.getKey(), "dec(addr)");
            } else if (!column.getKey().equals("Opcode")) {
                debugging.addDebugColumn(column.getKey(), column.getValue());
            }
        }

        debugging.addStatusEntry("Registers", "R0", "acc");
        debugging.addStatusEntry("Registers", "IP", "dec(pc)");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");
    }

    private static void configureTape(AbstractTapeContext tape, String title, boolean clearAtReset,
                                      boolean highlightHead, boolean editable) {
        tape.setTitle(title);
        tape.setAcceptTypes(TapeSymbol.Type.NUMBER, TapeSymbol.Type.STRING);
        tape.setLeftBounded(true);
        tape.setClearAtReset(clearAtReset);
        tape.setHighlightHeadPosition(highlightHead);
        tape.setEditable(editable);
    }

    @Override
    protected RunState stepInternal() {
        int current = ip;
        RamInstruction instruction = memory.read(current);
        if (instruction == null) {
            return RunState.STATE_STOPPED_BAD_INSTR;
        }
        addCycles(1);

        int next = current + 1;
        RunState state = RunState.STATE_RUNNING;
        switch (instruction.getOpcode()) {
            case READ:
                read(instruction);
                break;
            case WRITE:
                write(instruction);
                break;
            case LOAD:
                writeRegister(0, operand(instruction));
                break;
            case STORE:
                writeRegister(register(instruction), readRegister(0));
                break;
            case ADD:
                writeRegister(0, TapeSymbol.fromInt(accumulator() + number(operand(instruction))));
                break;
            case SUB:
                writeRegister(0, TapeSymbol.fromInt(accumulator() - number(operand(instruction))));
                break;
            case MUL:
                writeRegister(0, TapeSymbol.fromInt(accumulator() * number(operand(instruction))));
                break;
            case DIV:
                writeRegister(0, TapeSymbol.fromInt(accumulator() / number(operand(instruction))));
                break;
            case JMP:
                next = target(instruction);
                break;
            case JZ:
                if (isZero(readRegister(0))) {
                    next = target(instruction);
                }
                break;
            case JGTZ:
                if (isPositive(readRegister(0))) {
                    next = target(instruction);
                }
                break;
            case HALT:
                state = RunState.STATE_STOPPED_NORMAL;
                break;
            default:
                return RunState.STATE_STOPPED_BAD_INSTR;
        }
        ip = next;
        return state;
    }

    private void read(RamInstruction instruction) {
        int position = input.getHeadPosition();
        TapeSymbol symbol = input.read(position);
        reportInput(INPUT, position, toReported(symbol));
        input.moveRight();
        writeRegister(register(instruction), symbol);
    }

    private void write(RamInstruction instruction) {
        TapeSymbol symbol = operand(instruction);
        int position = output.getHeadPosition();
        output.write(position, symbol);
        reportOutput(OUTPUT, position, toReported(symbol));
        output.moveRight();
    }

    private TapeSymbol operand(RamInstruction instruction) {
        RamValue value = instruction.getOperand().orElseThrow();
        switch (instruction.getDirection()) {
            case CONSTANT:
                return value.getType() == RamValue.Type.NUMBER
                        ? TapeSymbol.fromInt(value.getNumber()) : TapeSymbol.fromString(value.getString());
            case DIRECT:
                return readRegister(value.getNumber());
            default:
                return readRegister(number(readRegister(value.getNumber())));
        }
    }

    private int register(RamInstruction instruction) {
        int register = instruction.getOperand().orElseThrow().getNumber();
        if (instruction.getDirection() == RamInstruction.Direction.INDIRECT) {
            return number(readRegister(register));
        }
        return register;
    }

    private int target(RamInstruction instruction) {
        RamLabel label = instruction.getLabel().orElseThrow();
        return label.getAddress();
    }

    private int accumulator() {
        return number(readRegister(0));
    }

    private TapeSymbol readRegister(int register) {
        TapeSymbol symbol = storage.getSymbolAt(register).orElse(TapeSymbol.EMPTY);
        reportInput(STORAGE, register, toReported(symbol));
        return symbol;
    }

    private void writeRegister(int register, TapeSymbol symbol) {
        storage.setSymbolAt(register, symbol);
        reportOutput(STORAGE, register, toReported(symbol));
    }

    private String peekRegister(int register) {
        return storage.getSymbolAt(register).orElse(TapeSymbol.EMPTY).toText();
    }

    // A text is zero when it is empty, and it is never positive
    private static boolean isZero(TapeSymbol symbol) {
        return symbol.type == TapeSymbol.Type.NUMBER ? symbol.number == 0 : symbol.isEmpty();
    }

    private static boolean isPositive(TapeSymbol symbol) {
        return symbol.type == TapeSymbol.Type.NUMBER && symbol.number > 0;
    }

    private static int number(TapeSymbol symbol) {
        if (symbol.type == TapeSymbol.Type.NUMBER) {
            return symbol.number;
        }
        if (symbol.isEmpty()) {
            return 0;
        }
        throw new IllegalArgumentException("Expected a number, but a register holds the text: " + symbol.toText());
    }

    private static Object toReported(TapeSymbol symbol) {
        return symbol.type == TapeSymbol.Type.NUMBER ? Integer.valueOf(symbol.number) : symbol.toText();
    }

    @Override
    protected void resetInternal(int address) {
        ip = address;
        List<RamValue> inputs = memory.getInputs();
        if (inputs.isEmpty()) {
            input.rewind();
        } else {
            input.clear();
            for (int i = 0; i < inputs.size(); i++) {
                RamValue value = inputs.get(i);
                input.setSymbolAt(i, value.getType() == RamValue.Type.NUMBER
                        ? TapeSymbol.fromInt(value.getNumber()) : TapeSymbol.fromString(value.getString()));
            }
        }
        storage.clear();
        output.clear();
    }

    @Override
    protected int getInstructionLocation() {
        return ip;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        ip = address;
    }

    @Override
    public int getAddressSpaceSize() {
        return RamMemoryContext.SIZE;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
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
