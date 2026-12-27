/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.rasp;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.cpu.rasp.gui.RaspDecoder;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.programs.RaspOpcodes.HALT;

public class EmulatorEngine {
    public final AtomicInteger IP = new AtomicInteger();
    public final DebuggingSupport debugger;
    private final AbstractTapeContext inputTape;
    private final AbstractTapeContext outputTape;
    private final RaspMemoryContext memory;
    private final Instruction[] dispatcher = new Instruction[]{
            null,
            this::read,
            this::write_c,
            this::write,
            this::load_c,
            this::load,
            this::store,
            this::add_c,
            this::add,
            this::sub_c,
            this::sub,
            this::mul_c,
            this::mul,
            this::div_c,
            this::div,
            this::jmp,
            this::jz,
            this::jgtz,
            this::halt
    };
    boolean debugStopped;

    public EmulatorEngine(RaspMemoryContext memory, AbstractTapeContext inputTape, AbstractTapeContext outputTape) {
        this.inputTape = Objects.requireNonNull(inputTape);
        this.outputTape = Objects.requireNonNull(outputTape);
        this.memory = Objects.requireNonNull(memory);
        debugger = new DebuggingSupport("RASP", StepView.AccessFormat.WORD, new RaspDecoder(memory));
        debugger.register("IP", 4, () -> Integer.toUnsignedLong(IP.get()));
        debugger.inspect("ACC", () -> memory.peek(0));
        debugger.inspect("INPUT", () -> inspect(inputTape, inputTape.getHeadPosition()));
        debugger.inspect("OUTPUT", () -> inspect(outputTape, Math.max(0, outputTape.getHeadPosition() - 1)));
        debugger.inspect("INPUT_POSITION", inputTape::getHeadPosition);
        debugger.inspect("OUTPUT_POSITION", outputTape::getHeadPosition);
        debugger.setDescription(String.join("\n",
                "Random Access Stored Program (RASP)",
                "",
                "Values: IP (instruction pointer), ACC (accumulator),",
                "INPUT (current input symbol), OUTPUT (last output symbol),",
                "INPUT_POSITION, OUTPUT_POSITION.",
                "Example: mem[IP]"));
        debugger.addFunction("mem", "mem[address]           Read one memory word.",
                args -> memory.peek(DebuggingSupport.location(args)));
    }

    private static Object inspect(AbstractTapeContext tape, int at) {
        TapeSymbol value = tape.readData(at).orElse(TapeSymbol.EMPTY);
        return value.type == TapeSymbol.Type.NUMBER ? value.number : value.string;
    }

    protected void reset(int location) {
        IP.set(location);
        int position = 0;
        inputTape.clear();
        for (int input : memory.getInputs()) {
            inputTape.writeData(position++, new TapeSymbol(input));
        }
        outputTape.clear();
    }

    public CPU.RunState step() throws IOException {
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

    private CPU.RunState stepInstruction() throws IOException {
        int opcode = readWord(IP.getAndIncrement());
        if (!memory.isInstruction(opcode)) {
            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }
        if (opcode > 0 && opcode <= HALT) {
            return dispatcher[opcode].execute();
        }
        return CPU.RunState.STATE_STOPPED_BAD_INSTR;
    }

    public boolean setInstructionLocation(int location) {
        if (location < 0) {
            return false;
        }
        IP.set(location);
        return true;
    }

    private CPU.RunState read() {
        int register = readWord(IP.getAndIncrement());
        int input = inputTape.readHead().number;

        inputTape.moveRight();
        writeWord(register, input);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState write_c() {
        int constant = readWord(IP.getAndIncrement());
        outputTape.writeHead(new TapeSymbol(constant));
        outputTape.moveRight();
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState write() {
        int register = readWord(IP.getAndIncrement());
        int value = readWord(register);
        outputTape.writeHead(new TapeSymbol(value));
        outputTape.moveRight();
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState load_c() {
        int value = readWord(IP.getAndIncrement());
        writeWord(0, value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState load() {
        int register = readWord(IP.getAndIncrement());
        writeWord(0, readWord(register));
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState store() {
        int register = readWord(IP.getAndIncrement());
        writeWord(register, readWord(0));
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState add_c() {
        int value = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        writeWord(0, r0 + value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState add() {
        int register = readWord(IP.getAndIncrement());
        int value = readWord(register);
        int r0 = readWord(0);
        writeWord(0, r0 + value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState sub_c() {
        int value = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        writeWord(0, r0 - value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState sub() {
        int register = readWord(IP.getAndIncrement());
        int value = readWord(register);
        int r0 = readWord(0);
        writeWord(0, r0 - value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState mul_c() {
        int value = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        writeWord(0, r0 * value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState mul() {
        int register = readWord(IP.getAndIncrement());
        int value = readWord(register);
        int r0 = readWord(0);
        writeWord(0, r0 * value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState div_c() {
        int value = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        if (value == 0) {
            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }
        writeWord(0, r0 / value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState div() {
        int register = readWord(IP.getAndIncrement());
        int value = readWord(register);
        int r0 = readWord(0);
        if (value == 0) {
            return CPU.RunState.STATE_STOPPED_BAD_INSTR;
        }
        writeWord(0, r0 / value);
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState jmp() {
        IP.set(readWord(IP.get()));
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState jz() {
        int address = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        if (r0 == 0) {
            IP.set(address);
        }
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState jgtz() {
        int address = readWord(IP.getAndIncrement());
        int r0 = readWord(0);
        if (r0 > 0) {
            IP.set(address);
        }
        return CPU.RunState.STATE_STOPPED_BREAK;
    }

    private CPU.RunState halt() {
        return CPU.RunState.STATE_STOPPED_NORMAL;
    }

    private int readWord(int address) {
        int value = memory.read(address);
        debugger.access(address, value, false);
        return value;
    }

    private void writeWord(int address, int value) {
        memory.write(address, value);
        debugger.access(address, value, true);
    }

    @FunctionalInterface
    private interface Instruction {
        CPU.RunState execute() throws IOException;
    }
}
