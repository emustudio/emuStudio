/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Sample;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Signal;

import java.util.Objects;

import static net.emustudio.plugins.cpu.intel8080.EmulatorEngine.*;

/**
 * What the front panel sees on the bus.
 * <p>
 * The engine does not know about it: even a check of a flag on each memory access makes the CPU measurably slower. If a
 * panel is open, the CPU executes instructions by {@link #step()}, which finds the last transfer of the instruction from
 * its opcode afterwards. An accepted interrupt leaves there its acknowledge cycle, not the push of the program counter.
 */
final class PanelBus {
    private static final int READ = Signal.MEMR.mask();
    private static final int READ_STACK = READ | Signal.STACK.mask();
    private static final int FETCH = READ | Signal.M1.mask();
    private static final int HALT = FETCH | Signal.HLTA.mask();
    private static final int WRITE = Signal.WO.mask();
    private static final int WRITE_STACK = WRITE | Signal.STACK.mask();
    private static final int INPUT = Signal.INP.mask();
    private static final int OUTPUT = Signal.OUT.mask() | WRITE;
    private static final int INTERRUPT = Signal.INT.mask() | Signal.M1.mask();

    private static final int NO_OPCODE = -1;
    private static final int M = 6; // (HL) in the place of a register

    private final EmulatorEngine engine;
    private MemoryContext<Byte> memory;
    private volatile ProtectedMemory protectedMemory; // null if not protected; changes only while the CPU is stopped

    private volatile boolean captured;
    private volatile long transfer; // signals << 24 | data << 16 | address
    private volatile boolean interrupted; // an interrupt was accepted since the last sample

    PanelBus(EmulatorEngine engine) {
        this.engine = Objects.requireNonNull(engine);
    }

    void setMemory(MemoryContext<Byte> memory) {
        this.memory = Objects.requireNonNull(memory);
        setWriteProtected(protectedMemory != null);
    }

    boolean isCaptured() {
        return captured;
    }

    void setCaptured(boolean captured) {
        this.captured = captured;
    }

    void reset() {
        transfer = engine.PC;
        interrupted = false;
    }

    /**
     * Executes one instruction, or accepts an interrupt, and remembers its last transfer.
     *
     * @return number of cycles
     * @throws Exception if the instruction failed
     */
    int step() throws Exception {
        int pc = engine.PC;
        int sp = engine.SP;
        int bc = engine.regs[REG_B] << 8 | engine.regs[REG_C];
        int de = engine.regs[REG_D] << 8 | engine.regs[REG_E];
        int hl = engine.regs[REG_H] << 8 | engine.regs[REG_L];
        engine.lastOpcode = NO_OPCODE;
        int cycles = engine.step();

        int opcode = engine.lastOpcode;
        int group = opcode >>> 6;
        if (opcode == NO_OPCODE) { // an interrupt; its instruction is not read from memory
            capture(pc, engine.lastInterrupt, INTERRUPT);
            interrupted = true;
        } else if (cycles == 0) { // an unknown instruction
            read(pc, FETCH);
        } else if (group == 0) {
            captureGroup0(opcode, pc, bc, de, hl);
        } else if (group == 3) {
            captureGroup3(opcode, pc, sp);
        } else if (opcode == 0x76) {
            read(pc, HALT);
        } else if ((opcode & 7) == M) {
            read(hl, READ);
        } else if (group == 1 && ((opcode >>> 3) & 7) == M) {
            write(hl, WRITE);
        } else {
            read(pc, FETCH);
        }
        return cycles;
    }

    private void captureGroup0(int opcode, int pc, int bc, int de, int hl) {
        int register = (opcode >>> 3) & 7;
        switch (opcode & 7) {
            case 1:
                if ((register & 1) == 0) {
                    read(pc + 2, READ); // LXI
                } else {
                    read(pc, FETCH);    // DAD
                }
                break;
            case 2:
                captureLoadOrStore(register, pc, bc, de);
                break;
            case 4:
            case 5:
                if (register == M) {
                    write(hl, WRITE);   // INR M, DCR M
                } else {
                    read(pc, FETCH);
                }
                break;
            case 6:
                if (register == M) {
                    write(hl, WRITE);   // MVI M
                } else {
                    read(pc + 1, READ);
                }
                break;
            default:
                read(pc, FETCH);
        }
    }

    private void captureLoadOrStore(int operation, int pc, int bc, int de) {
        boolean load = (operation & 1) != 0;
        int address;
        switch (operation >>> 1) {
            case 0:
                address = bc;                           // STAX B, LDAX B
                break;
            case 1:
                address = de;                           // STAX D, LDAX D
                break;
            case 2:
                address = readWord(pc + 1) + 1;         // SHLD, LHLD
                break;
            default:
                address = readWord(pc + 1);             // STA, LDA
        }
        if (load) {
            read(address, READ);
        } else {
            write(address, WRITE);
        }
    }

    private void captureGroup3(int opcode, int pc, int sp) {
        boolean stackUsed = engine.SP != sp;
        switch (opcode & 7) {
            case 0: // conditional RET
                if (stackUsed) {
                    popped();
                } else {
                    read(pc, FETCH);
                }
                break;
            case 1:
                if ((opcode & 8) == 0 || opcode == 0xC9) {
                    popped();           // POP, RET
                } else {
                    read(pc, FETCH);    // PCHL, SPHL
                }
                break;
            case 2: // conditional JMP
                read(pc + 2, READ);
                break;
            case 3:
                captureOther(opcode, pc);
                break;
            case 4: // conditional CALL
                if (stackUsed) {
                    pushed();
                } else {
                    read(pc + 2, READ);
                }
                break;
            case 6: // arithmetic with a constant
                read(pc + 1, READ);
                break;
            default: // PUSH, CALL, RST
                pushed();
        }
    }

    private void captureOther(int opcode, int pc) {
        int port;
        switch (opcode) {
            case 0xC3: // JMP
                read(pc + 2, READ);
                break;
            case 0xD3: // OUT; the 8080 puts the port to both halves of the address
                port = peek(pc + 1);
                capture(port << 8 | port, engine.regs[REG_A], OUTPUT);
                break;
            case 0xDB: // IN
                port = peek(pc + 1);
                capture(port << 8 | port, engine.regs[REG_A], INPUT);
                break;
            case 0xE3: // XTHL
                pushed();
                break;
            default: // XCHG, DI, EI
                read(pc, FETCH);
        }
    }

    private void pushed() {
        write(engine.SP + 1, WRITE_STACK);
    }

    private void popped() {
        read(engine.SP - 1, READ_STACK);
    }

    private void read(int address, int signals) {
        capture(address, peek(address), signals);
    }

    private void write(int address, int signals) {
        capture(address, protectedMemory == null ? peek(address) : protectedMemory.getLastWritten(), signals);
    }

    private int peek(int address) {
        return memory.peek(address & 0xFFFF) & 0xFF;
    }

    private int readWord(int address) {
        return peek(address) | peek(address + 1) << 8;
    }

    private void capture(int address, int data, int signals) {
        transfer = ((long) signals << 24) | (data & 0xFF) << 16 | (address & 0xFFFF);
    }

    // Any thread can call it
    Sample sample() {
        long transfer = this.transfer;
        int signals = (int) (transfer >>> 24);
        if (interrupted) {
            interrupted = false;
            signals |= Signal.INT.mask();
        }
        if (engine.INTE) {
            signals |= Signal.INTE.mask();
        }
        if (protectedMemory != null) {
            signals |= Signal.PROT.mask();
        }
        return new Sample((int) transfer & 0xFFFF, (int) (transfer >>> 16) & 0xFF, signals);
    }

    // The CPU must be stopped when calling these three
    void examine(int address) {
        engine.PC = address & 0xFFFF;
        read(engine.PC, READ);
    }

    void deposit(int address, byte data) {
        if (protectedMemory != null) {
            throw new IllegalStateException("Memory is protected");
        }
        engine.PC = address & 0xFFFF;
        memory.write(engine.PC, data);
        capture(engine.PC, data, WRITE);
    }

    void setWriteProtected(boolean writeProtected) {
        protectedMemory = writeProtected ? new ProtectedMemory(memory) : null;
        engine.setMemory(writeProtected ? protectedMemory : memory);
    }
}
