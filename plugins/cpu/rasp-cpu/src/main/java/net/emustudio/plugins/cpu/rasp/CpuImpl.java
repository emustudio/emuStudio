/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2016-2017  Michal Šipoš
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
package net.emustudio.plugins.cpu.rasp;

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
import net.emustudio.plugins.memory.rasp.api.RaspInstruction;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CPU of the RASP (random access stored program) machine.
 * <p>
 * The program and the registers share the memory; R0, the accumulator, is the cell 0. An instruction has the operation
 * code in one cell and the operand in the next one, except HALT. READ reads a number from the tape with the ID
 * {@value #INPUT}, WRITE writes a number to the tape {@value #OUTPUT}. An empty cell of the input tape reads as 0.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    static final String INPUT = "input";
    static final String OUTPUT = "output";

    // Written only by the emulation thread, or while the CPU is not running
    private volatile int ip;

    private RaspMemoryContext memory;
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
        memory = pool.getOrThrow(RaspMemoryContext.class);
        input = pool.getOrThrow(AbstractTapeContext.class, INPUT);
        output = pool.getOrThrow(AbstractTapeContext.class, OUTPUT);
        if (input == output) {
            throw new PluginInitializationException("The RASP CPU needs two different tapes");
        }
        configureTape(input, "Input tape", false, true);
        configureTape(output, "Output tape", true, false);
        decoder = new DecoderImpl(memory);

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("acc", "Accumulator (R0)", ValueType.number(32), () -> memory.peek(0)));
        debugging.register(Symbol.function("mem", "Number in a memory cell", ValueType.number(32),
                List.of(ValueType.number(16)), arguments -> memory.peek((int) arguments.number(0))));
        debugging.register(Symbol.function("cells", "Numbers in the cells of the instruction at the address",
                ValueType.TEXT, List.of(ValueType.number(16)), arguments -> peekCells((int) arguments.number(0))));

        debugging.clearDebugColumns();
        for (Map.Entry<String, String> column : Debugging.DEFAULT_DEBUG_COLUMNS) {
            if (column.getKey().equals("Address")) {
                debugging.addDebugColumn(column.getKey(), "dec(addr)");
            } else if (column.getKey().equals("Opcode")) {
                debugging.addDebugColumn("Cells", "cells(addr)");
            } else {
                debugging.addDebugColumn(column.getKey(), column.getValue());
            }
        }

        debugging.addStatusEntry("Registers", "R0", "sdec(acc, 32)");
        debugging.addStatusEntry("Registers", "IP", "dec(pc)");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");
    }

    private static void configureTape(AbstractTapeContext tape, String title, boolean clearAtReset, boolean editable) {
        tape.setTitle(title);
        tape.setAcceptTypes(TapeSymbol.Type.NUMBER);
        tape.setLeftBounded(true);
        tape.setClearAtReset(clearAtReset);
        tape.setHighlightHeadPosition(true);
        tape.setEditable(editable);
    }

    @Override
    protected RunState stepInternal() {
        int current = ip;
        Optional<RaspInstruction> decoded = RaspInstruction.fromCode(memory.read(current));
        if (decoded.isEmpty()) {
            return RunState.STATE_STOPPED_BAD_INSTR;
        }
        RaspInstruction instruction = decoded.get();
        addCycles(1);
        if (instruction == RaspInstruction.HALT) {
            ip = current + 1;
            return RunState.STATE_STOPPED_NORMAL;
        }

        int operand = memory.read(current + 1);
        int next = current + 2;
        switch (instruction) {
            case READ:
                memory.write(operand, read());
                break;
            case WRITE_CONSTANT:
                write(operand);
                break;
            case WRITE:
                write(memory.read(operand));
                break;
            case LOAD_CONSTANT:
                memory.write(0, operand);
                break;
            case LOAD:
                memory.write(0, memory.read(operand));
                break;
            case STORE:
                memory.write(operand, memory.read(0));
                break;
            case ADD_CONSTANT:
                memory.write(0, memory.read(0) + operand);
                break;
            case ADD:
                memory.write(0, memory.read(0) + memory.read(operand));
                break;
            case SUB_CONSTANT:
                memory.write(0, memory.read(0) - operand);
                break;
            case SUB:
                memory.write(0, memory.read(0) - memory.read(operand));
                break;
            case MUL_CONSTANT:
                memory.write(0, memory.read(0) * operand);
                break;
            case MUL:
                memory.write(0, memory.read(0) * memory.read(operand));
                break;
            case DIV_CONSTANT:
                memory.write(0, memory.read(0) / operand);
                break;
            case DIV:
                memory.write(0, memory.read(0) / memory.read(operand));
                break;
            case JMP:
                next = operand;
                break;
            case JZ:
                if (memory.read(0) == 0) {
                    next = operand;
                }
                break;
            case JGTZ:
                if (memory.read(0) > 0) {
                    next = operand;
                }
                break;
            default:
                return RunState.STATE_STOPPED_BAD_INSTR;
        }
        ip = next;
        return RunState.STATE_RUNNING;
    }

    private int read() {
        int position = input.getHeadPosition();
        int value = input.read(position).number;
        reportInput(INPUT, position, value);
        input.moveRight();
        return value;
    }

    private void write(int value) {
        int position = output.getHeadPosition();
        output.write(position, TapeSymbol.fromInt(value));
        reportOutput(OUTPUT, position, value);
        output.moveRight();
    }

    private String peekCells(int address) {
        int code = memory.peek(address);
        Optional<RaspInstruction> instruction = RaspInstruction.fromCode(code);
        if (instruction.isPresent() && instruction.get().getLength() == 2 && address + 1 < RaspMemoryContext.SIZE) {
            return code + " " + memory.peek(address + 1);
        }
        return String.valueOf(code);
    }

    @Override
    protected void resetInternal(int address) {
        ip = address;
        List<Integer> inputs = memory.getInputs();
        if (inputs.isEmpty()) {
            input.rewind();
        } else {
            input.clear();
            for (int i = 0; i < inputs.size(); i++) {
                input.setSymbolAt(i, TapeSymbol.fromInt(inputs.get(i)));
            }
        }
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
        return RaspMemoryContext.SIZE;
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
