/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ram;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.plugins.cpu.ram.gui.RamDecoder;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamValue;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

public class EmulatorEngine {
    public final AtomicInteger IP = new AtomicInteger();
    public final DebuggingSupport debugger;
    private final AbstractTapeContext inputTape;
    private final AbstractTapeContext outputTape;
    private final AbstractTapeContext storageTape;
    private final RamMemoryContext memory;
    boolean debugStopped;

    public EmulatorEngine(AbstractTapeContext inputTape, AbstractTapeContext outputTape,
                          AbstractTapeContext storageTape, RamMemoryContext memory) {
        this.inputTape = Objects.requireNonNull(inputTape);
        this.outputTape = Objects.requireNonNull(outputTape);
        this.storageTape = Objects.requireNonNull(storageTape);
        this.memory = Objects.requireNonNull(memory);
        debugger = new DebuggingSupport("RAM", List.of("input", "output", "storage"), new RamDecoder(memory));
        debugger.register("IP", 4, () -> Integer.toUnsignedLong(IP.get()));
        debugger.inspect("R0", () -> inspect(storageTape, 0));
        debugger.inspect("INPUT", () -> inspect(inputTape, inputTape.getHeadPosition()));
        debugger.inspect("OUTPUT", () -> inspect(outputTape, Math.max(0, outputTape.getHeadPosition() - 1)));
        debugger.inspect("INPUT_POSITION", inputTape::getHeadPosition);
        debugger.inspect("OUTPUT_POSITION", outputTape::getHeadPosition);
        debugger.setDescription(String.join("\n",
                "Random Access Machine (RAM)",
                "",
                "Values: IP (instruction pointer), R0 (storage cell 0),",
                "INPUT (current input symbol), OUTPUT (last output symbol),",
                "INPUT_POSITION, OUTPUT_POSITION.",
                "Example: storage[0] == 42"));
        debugger.addFunction("storage", "storage[index]         Inspect a storage cell.",
                args -> inspect(storageTape, DebuggingSupport.location(args)));
        debugger.addFunction("input", "input[index]           Inspect an input symbol.",
                args -> inspect(inputTape, DebuggingSupport.location(args)));
        debugger.addFunction("output", "output[index]          Inspect an output symbol.",
                args -> inspect(outputTape, DebuggingSupport.location(args)));
        accessFunction("read_storage", "storage", false,
                "read_storage[index]    Was this storage cell read by the tracked instruction?");
        accessFunction("write_storage", "storage", true,
                "write_storage[index]   Was it written by the tracked instruction?");
        accessFunction("read_input", "input", false,
                "read_input[index]      Was this input symbol read by the tracked instruction?");
        accessFunction("write_output", "output", true,
                "write_output[index]    Was this output symbol written by the tracked instruction?");
    }

    private void accessFunction(String name, String tape, boolean write, String help) {
        debugger.addFunction(name, help, args -> debugger.accessed(tape, DebuggingSupport.location(args), write));
    }

    private static Object inspect(AbstractTapeContext tape, int at) {
        return value(tape.readData(at).orElse(TapeSymbol.EMPTY));
    }

    private static Object value(TapeSymbol symbol) {
        return symbol.type == TapeSymbol.Type.NUMBER ? symbol.number : symbol.string;
    }

    private void tapeAccess(String tape, int at, TapeSymbol before, TapeSymbol after, boolean write) {
        if (debugger.requiresAccesses()) debugger.tapeAccess(tape, at, value(before), value(after), write);
    }

    public boolean setInstructionLocation(int location) {
        if (location < 0) {
            return false;
        }
        IP.set(location);
        return true;
    }

    public void reset(int location) {
        IP.set(location);
        int position = 0;
        inputTape.clear();
        for (RamValue input : memory.getInputs()) {
            inputTape.writeData(position++, toSymbol(input));
        }
        storageTape.clear();
        outputTape.clear();
    }

    public CPU.RunState step() {
        debugStopped = false;
        if (!debugger.begin(IP.get())) {
            debugStopped = true;
            return CPU.RunState.STATE_STOPPED_BREAK;
        }
        boolean completed = false;
        CPU.RunState result = CPU.RunState.STATE_STOPPED_BAD_INSTR;
        try {
            result = stepInstruction();
            completed = result != CPU.RunState.STATE_STOPPED_BAD_INSTR
                    && result != CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
        } finally {
            debugStopped = debugger.end(completed, IP.get()) && completed
                    && result == CPU.RunState.STATE_STOPPED_BREAK;
        }
        return result;
    }

    private Optional<TapeSymbol> readStorage(int at) {
        Optional<TapeSymbol> value = storageTape.readData(at);
        value.ifPresent(symbol -> tapeAccess("storage", at, symbol, symbol, false));
        return value;
    }

    private void writeStorage(int at, TapeSymbol value) {
        TapeSymbol before = debugger.isCapturing() ? storageTape.readData(at).orElse(TapeSymbol.EMPTY) : TapeSymbol.EMPTY;
        storageTape.writeData(at, value);
        tapeAccess("storage", at, before, value, true);
    }

    private void writeOutput(TapeSymbol value) {
        int at = outputTape.getHeadPosition();
        TapeSymbol before = debugger.isCapturing() ? outputTape.readData(at).orElse(TapeSymbol.EMPTY) : TapeSymbol.EMPTY;
        outputTape.writeHead(value);
        tapeAccess("output", at, before, value, true);
    }

    private CPU.RunState stepInstruction() {
        RamInstruction instruction = memory.read(IP.getAndIncrement());
        if (instruction == null) {
            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }

        switch (instruction.getOpcode()) {
            case READ:
                TapeSymbol input = inputTape.readHead();
                tapeAccess("input", inputTape.getHeadPosition(), input, input, false);
                inputTape.moveRight();
                getRegisterNumber(instruction).ifPresent(r -> writeStorage(r, input));
                break;
            case WRITE:
                evaluateOperand(instruction).ifPresent(this::writeOutput);
                outputTape.moveRight();
                break;
            case LOAD:
                evaluateOperand(instruction).ifPresent(v -> writeStorage(0, v));
                break;
            case STORE:
                TapeSymbol r0 = readStorage(0).orElse(TapeSymbol.EMPTY);
                getRegisterNumber(instruction).ifPresent(r -> writeStorage(r, r0));
                break;
            case ADD:
                evaluateOperand(instruction).ifPresent(v -> arithmetic(v, Integer::sum));
                break;
            case SUB:
                evaluateOperand(instruction).ifPresent(v -> arithmetic(v, (a, b) -> a - b));
                break;
            case MUL:
                evaluateOperand(instruction).ifPresent(v -> arithmetic(v, (a, b) -> a * b));
                break;
            case DIV:
                evaluateOperand(instruction).ifPresent(v -> arithmetic(v, (a, b) -> a / b));
                break;
            case JMP: {
                RamLabel label = instruction.getLabel();
                if (label != null) {
                    IP.set(label.getAddress());
                } else {
                    throw new RuntimeException("Instruction operand contains non-numeric value: " + instruction);
                }
                break;
            }
            case JZ: {
                if (isEmpty(readStorage(0).orElse(TapeSymbol.EMPTY))) {
                    RamLabel label = instruction.getLabel();
                    if (label != null) {
                        IP.set(label.getAddress());
                    } else {
                        throw new RuntimeException("Instruction operand contains non-numeric value: " + instruction);
                    }
                }
                break;
            }
            case JGTZ: {
                if (getR0() > 0) {
                    RamLabel label = instruction.getLabel();
                    if (label != null) {
                        IP.set(label.getAddress());
                    } else {
                        throw new RuntimeException("Instruction operand contains non-numeric value: " + instruction);
                    }
                }
                break;
            }
            case HALT:
                return CPU.RunState.STATE_STOPPED_NORMAL;
            default:
                return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private int getR0() {
        return readStorage(0)
                .orElse(TapeSymbol.EMPTY)
                .number;
    }

    private boolean isEmpty(TapeSymbol s) {
        switch (s.type) {
            case NUMBER:
                return s.number == 0;
            case STRING:
                return s.string == null || s.string.isEmpty();
        }
        throw new RuntimeException("Unexpected symbol type: " + s);
    }

    private void arithmetic(TapeSymbol operand, BiFunction<Integer, Integer, Integer> operation) {
        writeStorage(0, TapeSymbol.fromInt(operation.apply(getR0(), operand.number)));
    }

    private Optional<Integer> getRegisterNumber(RamInstruction instruction) {
        RamValue operand = instruction.getOperand();
        if (operand == null) return Optional.empty();
        switch (instruction.getDirection()) {
            case CONSTANT:
            case DIRECT:
                return Optional.of(operand.getNumberValue());
            case INDIRECT:
                return readStorage(operand.getNumberValue())
                        .map(t -> t.number);
        }
        throw new RuntimeException("Unexpected direction: " + instruction.getDirection());
    }

    private Optional<TapeSymbol> evaluateOperand(RamInstruction instruction) {
        RamValue operand = instruction.getOperand();
        if (operand == null) return Optional.empty();
        switch (instruction.getDirection()) {
            case CONSTANT:
                return Optional.of(toSymbol(operand));
            case DIRECT:
                return readStorage(operand.getNumberValue());
            case INDIRECT:
                return readStorage(operand.getNumberValue())
                        .map(t -> t.number)
                        .flatMap(this::readStorage);
        }
        throw new IllegalStateException("Unexpected direction: " + instruction.getDirection());
    }

    private TapeSymbol toSymbol(RamValue value) {
        return (value.getType() == RamValue.Type.NUMBER) ?
                new TapeSymbol(value.getNumberValue()) : new TapeSymbol(value.getStringValue());
    }
}
