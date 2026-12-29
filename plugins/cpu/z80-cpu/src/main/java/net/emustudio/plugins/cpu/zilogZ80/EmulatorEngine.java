/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80.InternalCyclesListener;
import net.jcip.annotations.NotThreadSafe;

import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.plugins.cpu.zilogZ80.DispatchTables.*;
import static net.emustudio.plugins.cpu.zilogZ80.EmulatorTables.*;

/**
 * Registers and instructions of the Z80. Only the emulation thread uses it, except {@link #requestInterrupt(byte[])}
 * and {@link #requestNonMaskableInterrupt()}. Other threads read the registers only while the CPU is stopped.
 */
@NotThreadSafe
public class EmulatorEngine {
    public static final int REG_A = 7, REG_B = 0, REG_C = 1, REG_D = 2, REG_E = 3, REG_H = 4, REG_L = 5;

    public static final int FLAG_S = 0x80, FLAG_Z = 0x40, FLAG_Y = 0x20, FLAG_H = 0x10, FLAG_X = 0x8, FLAG_PV = 0x4, FLAG_N = 0x02, FLAG_C = 0x1;
    public static final int FLAG_SZP = FLAG_S | FLAG_Z | FLAG_PV;
    private static final int FLAG_SZC = FLAG_S | FLAG_Z | FLAG_C;
    private static final int FLAG_XY = FLAG_X | FLAG_Y;

    private static final int OPCODE_CALL = 0xCD;
    private static final int OPCODE_RST_MASK = 0xC7;
    private static final int INTERRUPT_PENDING = 1 << 24;
    private static final int NMI_PENDING = 1 << 25;

    private final static int[] CONDITION = new int[]{
            FLAG_Z, FLAG_Z, FLAG_C, FLAG_C, FLAG_PV, FLAG_PV, FLAG_S, FLAG_S
    };
    private final static int[] CONDITION_VALUES = new int[]{
            0, FLAG_Z, 0, FLAG_C, 0, FLAG_PV, 0, FLAG_S
    };

    private final CpuImpl cpu;
    private MemoryContext<Byte> memory;
    private MemoryContext<Byte> dataMemory; // the same memory, but it can report reads
    private volatile InternalCyclesListener internalCyclesListener;

    // Up to 3 bytes of the maskable interrupt and INTERRUPT_PENDING, and NMI_PENDING; or 0
    private final AtomicInteger interruptRequest = new AtomicInteger();

    public final int[] regs = new int[8];
    public final int[] regs2 = new int[8];
    public final boolean[] IFF = new boolean[2]; // interrupt enable flip-flops

    public int flags = 2;
    public int flags2 = 2;

    // special registers
    public int PC = 0, SP = 0, IX = 0, IY = 0;
    public int I = 0, R = 0; // interrupt r., refresh r.
    public int memptr = 0; // internal register, https://gist.github.com/drhelius/8497817
    public int Q = 0; // internal register
    public int lastQ = 0; // internal register

    public byte interruptMode = 0;

    RunState runState = RunState.STATE_STOPPED_BREAK;
    private boolean interruptSkip; // when EI enabled, skip next instruction interrupt
    private boolean halted; // HALT waits for an interrupt; PC points to the HALT
    private boolean iff2Read; // the last instruction was LD A,I or LD A,R

    private int lastOpcode;

    EmulatorEngine(CpuImpl cpu) {
        this.cpu = cpu;
    }

    void setMemory(MemoryContext<Byte> memory) {
        this.memory = memory;
        this.dataMemory = memory;
    }

    void setDataMemory(MemoryContext<Byte> dataMemory) {
        this.dataMemory = dataMemory;
    }

    void setInternalCyclesListener(InternalCyclesListener listener) {
        this.internalCyclesListener = listener;
    }

    void requestInterrupt(byte[] data) {
        if (data == null) {
            throw new IllegalArgumentException("Interrupt data must not be null");
        }
        int request = INTERRUPT_PENDING | (data.length > 0 ? data[0] & 0xFF : 0xFF);
        if (data.length > 1) {
            request |= (data[1] & 0xFF) << 8;
        }
        if (data.length > 2) {
            request |= (data[2] & 0xFF) << 16;
        }
        int current;
        do {
            current = interruptRequest.get();
        } while (!interruptRequest.compareAndSet(current, (current & NMI_PENDING) | request));
    }

    void cancelInterrupt() {
        int current;
        do {
            current = interruptRequest.get();
        } while (!interruptRequest.compareAndSet(current, current & NMI_PENDING));
    }

    void requestNonMaskableInterrupt() {
        int current;
        do {
            current = interruptRequest.get();
        } while (!interruptRequest.compareAndSet(current, current | NMI_PENDING));
    }

    void reset(int address) {
        IX = IY = 0;
        SP = 0xFFFF;
        I = R = 0;
        memptr = 0;
        Q = lastQ = 0;
        Arrays.fill(regs, 0);
        Arrays.fill(regs2, 0);
        flags = 0;
        flags2 = 0;
        interruptMode = 0;
        IFF[0] = false;
        IFF[1] = false;
        interruptSkip = false;
        halted = false;
        iff2Read = false;
        PC = address;
        interruptRequest.set(0);
        runState = RunState.STATE_STOPPED_BREAK;
    }

    void setPC(int address) {
        PC = address;
        halted = false;
    }

    /**
     * Executes one instruction, or accepts an interrupt.
     *
     * @return number of cycles; {@link #runState} tells if the CPU can go on
     * @throws Exception if the instruction failed
     */
    int step() throws Exception {
        runState = RunState.STATE_RUNNING;
        lastQ = Q;
        Q = 0;
        boolean skip = interruptSkip;
        interruptSkip = false;
        if (interruptRequest.get() != 0) {
            int cycles = acceptInterrupt(skip);
            if (cycles > 0) {
                return cycles;
            }
        }
        iff2Read = false;
        if (halted) {
            memory.read((PC + 1) & 0xFFFF); // the CPU fetches the next opcode again and again, and ignores it
            refresh();
            return 4;
        }
        try {
            return DISPATCH(DISPATCH_TABLE);
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new Exception(e);
        }
    }

    /**
     * Accepts a pending interrupt. A maskable interrupt is lost if interrupts are disabled.
     *
     * @param skip the previous instruction was EI, so maskable interrupts must wait
     * @return number of cycles, or 0 if no interrupt was accepted
     */
    private int acceptInterrupt(boolean skip) {
        int request = interruptRequest.get();
        if ((request & NMI_PENDING) != 0) {
            while (!interruptRequest.compareAndSet(request, request & ~NMI_PENDING)) {
                request = interruptRequest.get();
            }
            IFF[0] = false;
            pushReturnAddress(5);
            PC = 0x66;
            cpu.interruptAccepted("NMI");
            return 11;
        }
        if (skip) {
            return 0;
        }
        while (!interruptRequest.compareAndSet(request, request & NMI_PENDING)) {
            request = interruptRequest.get();
        }
        if ((request & INTERRUPT_PENDING) == 0 || !IFF[0]) {
            return 0;
        }

        int data = request & 0xFF;
        switch (interruptMode) {
            case 1:
                acceptMaskableInterrupt();
                PC = memptr = 0x38;
                cpu.interruptAccepted("IM 1");
                return 13;
            case 2:
                int vector = (I << 8) | data;
                acceptMaskableInterrupt();
                PC = memptr = readWord(vector);
                cpu.interruptAccepted("IM 2 vector " + Numbers.formatHex(vector, 16));
                return 19;
            default:
                if ((data & OPCODE_RST_MASK) == OPCODE_RST_MASK) {
                    acceptMaskableInterrupt();
                    PC = memptr = data & 0x38;
                    cpu.interruptAccepted("RST " + Numbers.formatHex(PC, 8));
                    return 13;
                } else if (data == OPCODE_CALL) {
                    acceptMaskableInterrupt();
                    PC = memptr = (request >>> 8) & 0xFFFF;
                    cpu.interruptAccepted("CALL " + Numbers.formatHex(PC, 16));
                    return 19;
                }
                return 0;
        }
    }

    private void acceptMaskableInterrupt() {
        IFF[0] = IFF[1] = false;
        if (iff2Read) { // the NMOS Z80 clears IFF2 too early, so LD A,I and LD A,R read 0
            flags &= ~FLAG_PV;
        }
        pushReturnAddress(7);
    }

    private void pushReturnAddress(int acknowledgeCycles) {
        if (halted) {
            PC = (PC + 1) & 0xFFFF;
            halted = false;
        }
        internalCycles(PC, acknowledgeCycles);
        refresh();
        pushWord(PC);
    }

    int CB_DISPATCH() throws Throwable {
        return DISPATCH(DISPATCH_TABLE_CB);
    }

    int DD_DISPATCH() throws Throwable {
        return PREFIX_DISPATCH(DISPATCH_TABLE_DD);
    }

    int DD_CB_DISPATCH() throws Throwable {
        return SPECIAL_CB_DISPATCH(DISPATCH_TABLE_DD_CB);
    }

    int ED_DISPATCH() throws Throwable {
        return DISPATCH(DISPATCH_TABLE_ED);
    }

    int FD_DISPATCH() throws Throwable {
        return PREFIX_DISPATCH(DISPATCH_TABLE_FD);
    }

    int FD_CB_DISPATCH() throws Throwable {
        return SPECIAL_CB_DISPATCH(DISPATCH_TABLE_FD_CB);
    }

    private int DISPATCH(MethodHandle[] table) throws Throwable {
        fetchOpcode();
        MethodHandle instr = table[lastOpcode];
        // only the ED table has gaps; such instructions do nothing
        return instr == null ? 8 : (int) instr.invokeExact(this);
    }

    private void fetchOpcode() {
        lastOpcode = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        refresh();
    }

    /**
     * Dispatches an instruction after DD or FD prefix. In a sequence of prefixes only the last one is effective, the
     * others take 4 cycles each. The same applies to a prefix of an instruction which does not use HL; the table does not
     * have it.
     *
     * @param table dispatch table of the prefix
     * @return number of cycles
     */
    private int PREFIX_DISPATCH(MethodHandle[] table) throws Throwable {
        int cycles = 0;
        // the whole memory can be filled with prefixes; the CPU must be still possible to stop
        for (int i = 0; i < 0x10000; i++) {
            fetchOpcode();
            if (lastOpcode == 0xDD) {
                table = DISPATCH_TABLE_DD;
            } else if (lastOpcode == 0xFD) {
                table = DISPATCH_TABLE_FD;
            } else {
                MethodHandle instr = table[lastOpcode];
                if (instr != null) {
                    return cycles + (int) instr.invokeExact(this);
                }
                return cycles + 4 + (int) DISPATCH_TABLE[lastOpcode].invokeExact(this);
            }
            cycles += 4;
        }
        return cycles;
    }

    int SPECIAL_CB_DISPATCH(MethodHandle[] table) throws Throwable {
        byte operand = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;

        // it is an ordinary memory read, so R stays
        lastOpcode = memory.read(PC) & 0xFF;
        internalCycles(PC, 2);
        PC = (PC + 1) & 0xFFFF;
        return (int) table[lastOpcode].invokeExact(this, operand);
    }

    private int getreg(int reg) {
        if (reg == 6) {
            int hl = (regs[REG_H] << 8) | regs[REG_L];
            int value = dataMemory.read(hl) & 0xFF;
            internalCycles(hl, 1);
            return value;
        }
        return regs[reg];
    }

    private void putreg(int reg, int val) {
        if (reg == 6) {
            memory.write((regs[REG_H] << 8) | regs[REG_L], (byte) (val & 0xFF));
        } else {
            regs[reg] = val & 0xFF;
        }
    }

    private void putpair(int reg, int val) {
        int high = (val >>> 8) & 0xFF;
        int low = val & 0xFF;
        int index = reg * 2;

        if (reg == 3) {
            SP = val;
        } else {
            regs[index] = high;
            regs[index + 1] = low;
        }
    }

    private int getpair(int reg) {
        if (reg == 3) {
            return SP;
        }
        int index = reg * 2;
        return regs[index] << 8 | regs[index + 1];
    }

    private boolean getCC1(int cc) {
        switch (cc) {
            case 0:
                return ((flags & FLAG_Z) == 0); // NZ
            case 1:
                return ((flags & FLAG_Z) != 0); // Z
            case 2:
                return ((flags & FLAG_C) == 0); // NC
            case 3:
                return ((flags & FLAG_C) != 0); // C
        }
        return false;
    }

    private int fetchWord() {
        return (memory.read(PC) & 0xFF) | (memory.read((PC + 1) & 0xFFFF) & 0xFF) << 8;
    }

    private int readWord(int address) {
        return (dataMemory.read(address) & 0xFF) | (dataMemory.read((address + 1) & 0xFFFF) & 0xFF) << 8;
    }

    private void writeWord(int address, int value) {
        memory.write(address, (byte) value);
        memory.write((address + 1) & 0xFFFF, (byte) (value >>> 8));
    }

    private void pushWord(int value) {
        SP = (SP - 1) & 0xFFFF;
        memory.write(SP, (byte) (value >>> 8));
        SP = (SP - 1) & 0xFFFF;
        memory.write(SP, (byte) value);
    }

    /**
     * Swaps a register pair with the top of the stack.
     *
     * @param value value of the register pair
     * @return new value of the register pair
     */
    private int swapStackTop(int value) {
        int result = readWord(SP);
        int high = (SP + 1) & 0xFFFF;
        internalCycles(high, 1);
        memory.write(high, (byte) (value >>> 8));
        memory.write(SP, (byte) value);
        internalCycles(SP, 2);
        memptr = result;
        return result;
    }

    /**
     * Reads the displacement of an instruction which uses (IX+d) or (IY+d).
     *
     * @param index value of IX or IY
     * @return effective address
     */
    private int indexedAddress(int index) {
        byte displacement = memory.read(PC);
        internalCycles(PC, 5);
        PC = (PC + 1) & 0xFFFF;
        memptr = (index + displacement) & 0xFFFF;
        return memptr;
    }

    /**
     * Moves PC by the offset which was just read.
     */
    private void jumpRelative(byte offset) {
        internalCycles((PC - 1) & 0xFFFF, 5);
        PC = (PC + offset) & 0xFFFF;
        memptr = PC;
    }

    /**
     * Tells that the CPU works internally, without reading or writing. The address stays on the address bus.
     */
    private void internalCycles(int address, int cycles) {
        InternalCyclesListener listener = internalCyclesListener;
        if (listener != null) {
            listener.internalCycles(address, cycles);
        }
    }

    private void internalRefreshCycles(int cycles) {
        internalCycles((I << 8) | R, cycles);
    }

    private void refresh() {
        R = (R & 0x80) | (((R & 0x7F) + 1) & 0x7F);
        InternalCyclesListener listener = internalCyclesListener;
        if (listener != null) {
            listener.refreshed((I << 8) | R);
        }
    }

    int I_NOP() {
        return 4;
    }

    int I_LD_REF_BC_A() {
        int bc = regs[REG_B] << 8 | regs[REG_C];
        memory.write(bc, (byte) regs[REG_A]);
        memptr = (regs[REG_A] << 8) | ((bc + 1) & 0xFF);
        return 7;
    }

    int I_LD_BC_NN() {
        return I_LD_RP_NN(REG_C, REG_B);
    }

    int I_LD_DE_NN() {
        return I_LD_RP_NN(REG_E, REG_D);
    }

    int I_LD_HL_NN() {
        return I_LD_RP_NN(REG_L, REG_H);
    }

    int I_LD_SP_NN() {
        SP = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        return 10;
    }

    int I_LD_RP_NN(int low, int high) {
        int tmp = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        regs[high] = tmp >>> 8;
        regs[low] = tmp & 0xFF;
        return 10;
    }

    int I_INC_BC() {
        return I_INC_RP(REG_C, REG_B, regs[REG_B] << 8 | regs[REG_C]);
    }

    int I_INC_DE() {
        return I_INC_RP(REG_E, REG_D, regs[REG_D] << 8 | regs[REG_E]);
    }

    int I_INC_HL() {
        return I_INC_RP(REG_L, REG_H, regs[REG_H] << 8 | regs[REG_L]);
    }

    int I_INC_SP() {
        internalRefreshCycles(2);
        SP = (SP + 1) & 0xFFFF;
        return 6;
    }

    int I_INC_IX() {
        internalRefreshCycles(2);
        IX = (IX + 1) & 0xFFFF;
        return 10;
    }

    int I_INC_IY() {
        internalRefreshCycles(2);
        IY = (IY + 1) & 0xFFFF;
        return 10;
    }

    int I_INC_RP(int low, int high, int value) {
        internalRefreshCycles(2);
        int result = (value + 1) & 0xFFFF;
        regs[high] = result >>> 8;
        regs[low] = result & 0xFF;
        return 6;
    }

    int I_INC_B() {
        regs[REG_B] = I_INC(regs[REG_B]);
        return 4;
    }

    int I_INC_C() {
        regs[REG_C] = I_INC(regs[REG_C]);
        return 4;
    }

    int I_INC_D() {
        regs[REG_D] = I_INC(regs[REG_D]);
        return 4;
    }

    int I_INC_E() {
        regs[REG_E] = I_INC(regs[REG_E]);
        return 4;
    }

    int I_INC_H() {
        regs[REG_H] = I_INC(regs[REG_H]);
        return 4;
    }

    int I_INC_L() {
        regs[REG_L] = I_INC(regs[REG_L]);
        return 4;
    }

    int I_INC_A() {
        regs[REG_A] = I_INC(regs[REG_A]);
        return 4;
    }

    int I_INC_REF_HL() {
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int value = dataMemory.read(hl) & 0xFF;
        internalCycles(hl, 1);
        memory.write(hl, (byte) I_INC(value));
        return 11;
    }

    int I_INC_IXH() {
        IX = ((I_INC(IX >>> 8) << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_INC_IYH() {
        IY = ((I_INC(IY >>> 8) << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_INC_IXL() {
        IX = ((IX & 0xFF00) | I_INC(IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_INC_IYL() {
        IY = ((IY & 0xFF00) | I_INC(IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_INC(int value) {
        int sum = (value + 1) & 0x1FF;
        int sumByte = sum & 0xFF;
        flags = TABLE_SZ[sumByte] | (TABLE_HP[sum ^ 1 ^ value]) | (flags & FLAG_C) | TABLE_XY[sumByte];
        Q = flags;
        return sumByte;
    }

    int I_DEC_BC() {
        return I_DEC_RP(REG_C, REG_B, regs[REG_B] << 8 | regs[REG_C]);
    }

    int I_DEC_DE() {
        return I_DEC_RP(REG_E, REG_D, regs[REG_D] << 8 | regs[REG_E]);
    }

    int I_DEC_HL() {
        return I_DEC_RP(REG_L, REG_H, regs[REG_H] << 8 | regs[REG_L]);
    }

    int I_DEC_SP() {
        internalRefreshCycles(2);
        SP = (SP - 1) & 0xFFFF;
        return 6;
    }

    int I_DEC_IX() {
        internalRefreshCycles(2);
        IX = (IX - 1) & 0xFFFF;
        return 10;
    }

    int I_DEC_IY() {
        internalRefreshCycles(2);
        IY = (IY - 1) & 0xFFFF;
        return 10;
    }

    int I_DEC_RP(int low, int high, int value) {
        internalRefreshCycles(2);
        value = (value - 1) & 0xFFFF;
        regs[high] = value >>> 8;
        regs[low] = value & 0xFF;
        return 6;
    }

    int I_DEC_B() {
        regs[REG_B] = I_DEC(regs[REG_B]);
        return 4;
    }

    int I_DEC_C() {
        regs[REG_C] = I_DEC(regs[REG_C]);
        return 4;
    }

    int I_DEC_D() {
        regs[REG_D] = I_DEC(regs[REG_D]);
        return 4;
    }

    int I_DEC_E() {
        regs[REG_E] = I_DEC(regs[REG_E]);
        return 4;
    }

    int I_DEC_H() {
        regs[REG_H] = I_DEC(regs[REG_H]);
        return 4;
    }

    int I_DEC_L() {
        regs[REG_L] = I_DEC(regs[REG_L]);
        return 4;
    }

    int I_DEC_A() {
        regs[REG_A] = I_DEC(regs[REG_A]);
        return 4;
    }

    int I_DEC_REF_HL() {
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int value = dataMemory.read(hl) & 0xFF;
        internalCycles(hl, 1);
        memory.write(hl, (byte) I_DEC(value));
        return 11;
    }

    int I_DEC_IXH() {
        IX = ((I_DEC(IX >>> 8) << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_DEC_IYH() {
        IY = ((I_DEC(IY >>> 8) << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_DEC_IXL() {
        IX = ((IX & 0xFF00) | (I_DEC(IX & 0xFF) & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_DEC_IYL() {
        IY = ((IY & 0xFF00) | (I_DEC(IY & 0xFF) & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_DEC_REF_IX_N() {
        return I_DEC_REF_II_N(IX);
    }

    int I_DEC_REF_IY_N() {
        return I_DEC_REF_II_N(IY);
    }

    int I_DEC(int value) {
        int sum = (value - 1) & 0x1FF;
        int sumByte = sum & 0xFF;
        flags = TABLE_SUB[sumByte] | (TABLE_HP[sum ^ 1 ^ value]) | (flags & FLAG_C) | TABLE_XY[sumByte];
        Q = flags;
        return sumByte;
    }

    int I_DEC_REF_II_N(int special) {
        int address = indexedAddress(special);
        int value = dataMemory.read(address) & 0xFF;
        internalCycles(address, 1);

        int sum = (value - 1) & 0x1FF;
        int sumByte = sum & 0xFF;

        flags = TABLE_SUB[sumByte] | (TABLE_HP[sum ^ 1 ^ value]) | (flags & FLAG_C) | TABLE_XY[sumByte];
        memory.write(address, (byte) sumByte);
        Q = flags;
        return 23;
    }

    int I_LD_B_N() {
        return I_LD_R_N(REG_B);
    }

    int I_LD_C_N() {
        return I_LD_R_N(REG_C);
    }

    int I_LD_D_N() {
        return I_LD_R_N(REG_D);
    }

    int I_LD_E_N() {
        return I_LD_R_N(REG_E);
    }

    int I_LD_H_N() {
        return I_LD_R_N(REG_H);
    }

    int I_LD_L_N() {
        return I_LD_R_N(REG_L);
    }

    int I_LD_A_N() {
        return I_LD_R_N(REG_A);
    }

    int I_LD_REF_HL_N() {
        memory.write((regs[REG_H] << 8) | regs[REG_L], memory.read(PC));
        PC = (PC + 1) & 0xFFFF;
        return 10;
    }

    int I_LD_R_N(int reg) {
        regs[reg] = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        return 7;
    }

    int I_LD_REF_IX_D_N() {
        return I_LD_REF_II_D_N(IX);
    }

    int I_LD_REF_IY_D_N() {
        return I_LD_REF_II_D_N(IY);
    }

    int I_LD_REF_II_D_N(int special) {
        byte disp = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        byte number = memory.read(PC);
        internalCycles(PC, 2);
        PC = (PC + 1) & 0xFFFF;
        int address = (special + disp) & 0xFFFF;
        memptr = address;
        memory.write(address, number);
        return 19;
    }

    int I_ADD_HL_BC() {
        return I_ADD_HL_RP(regs[REG_B] << 8 | regs[REG_C]);
    }

    int I_ADD_HL_DE() {
        return I_ADD_HL_RP(regs[REG_D] << 8 | regs[REG_E]);
    }

    int I_ADD_HL_HL() {
        return I_ADD_HL_RP(regs[REG_H] << 8 | regs[REG_L]);
    }

    int I_ADD_HL_SP() {
        return I_ADD_HL_RP(SP);
    }

    int I_ADD_IX_BC() {
        return I_ADD_IX_RP(regs[REG_B] << 8 | regs[REG_C]);
    }

    int I_ADD_IX_DE() {
        return I_ADD_IX_RP(regs[REG_D] << 8 | regs[REG_E]);
    }

    int I_ADD_IX_IX() {
        return I_ADD_IX_RP(IX);
    }

    int I_ADD_IX_SP() {
        return I_ADD_IX_RP(SP);
    }

    int I_ADD_IY_BC() {
        return I_ADD_IY_RP(regs[REG_B] << 8 | regs[REG_C]);
    }

    int I_ADD_IY_DE() {
        return I_ADD_IY_RP(regs[REG_D] << 8 | regs[REG_E]);
    }

    int I_ADD_IY_IY() {
        return I_ADD_IY_RP(IY);
    }

    int I_ADD_IY_SP() {
        return I_ADD_IY_RP(SP);
    }

    int I_ADD_HL_RP(int rp) {
        internalRefreshCycles(7);
        int res = I_ADD_SRC_RP((regs[REG_H] << 8) | regs[REG_L], rp);
        regs[REG_H] = (res >>> 8) & 0xFF;
        regs[REG_L] = res & 0xFF;
        return 11;
    }

    int I_ADD_IX_RP(int rp) {
        internalRefreshCycles(7);
        memptr = (IX + 1) & 0xFFFF;
        IX = I_ADD_SRC_RP2(IX, rp);
        Q = flags;
        return 15;
    }

    int I_ADD_IY_RP(int rp) {
        internalRefreshCycles(7);
        memptr = (IY + 1) & 0xFFFF;
        IY = I_ADD_SRC_RP2(IY, rp);
        Q = flags;
        return 15;
    }

    int I_ADD_SRC_RP(int src, int rp) {
        int res = I_ADD_SRC_RP2(src, rp);
        Q = flags;
        return res & 0xFFFF;
    }

    int I_ADD_SRC_RP2(int src, int rp) {
        memptr = (src + 1) & 0xFFFF;
        int res = src + rp;
        flags = (flags & FLAG_SZP) |
                (((src ^ res ^ rp) >>> 8) & FLAG_H) |
                ((res >>> 16) & FLAG_C) | TABLE_XY[(res >>> 8) & 0xFF];
        return res & 0xFFFF;
    }

    int I_POP_BC() {
        return I_POP_RP(REG_C, REG_B);
    }

    int I_POP_DE() {
        return I_POP_RP(REG_E, REG_D);
    }

    int I_POP_HL() {
        return I_POP_RP(REG_L, REG_H);
    }

    int I_POP_AF() {
        int value = readWord(SP);
        SP = (SP + 2) & 0xFFFF;
        regs[REG_A] = value >>> 8;
        flags = value & 0xFF;
        return 10;
    }

    int I_POP_IX() {
        IX = readWord(SP);
        SP = (SP + 2) & 0xFFFF;
        return 14;
    }

    int I_POP_IY() {
        IY = readWord(SP);
        SP = (SP + 2) & 0xFFFF;
        return 14;
    }

    int I_POP_RP(int low, int high) {
        int value = readWord(SP);
        SP = (SP + 2) & 0xFFFF;
        regs[low] = value & 0xFF;
        regs[high] = value >>> 8;
        return 10;
    }

    int I_PUSH_BC() {
        return I_PUSH_RP((regs[REG_B] << 8) | regs[REG_C]);
    }

    int I_PUSH_DE() {
        return I_PUSH_RP((regs[REG_D] << 8) | regs[REG_E]);
    }

    int I_PUSH_HL() {
        return I_PUSH_RP((regs[REG_H] << 8) | regs[REG_L]);
    }

    int I_PUSH_AF() {
        return I_PUSH_RP((regs[REG_A] << 8) | (flags & 0xFF));
    }

    int I_PUSH_IX() {
        internalRefreshCycles(1);
        pushWord(IX);
        return 15;
    }

    int I_PUSH_IY() {
        internalRefreshCycles(1);
        pushWord(IY);
        return 15;
    }

    int I_PUSH_RP(int value) {
        internalRefreshCycles(1);
        pushWord(value);
        return 11;
    }

    int I_RET_CC() {
        internalRefreshCycles(1);
        int cc = (lastOpcode >>> 3) & 7;
        if ((flags & CONDITION[cc]) == CONDITION_VALUES[cc]) {
            PC = readWord(SP);
            memptr = PC;
            SP = (SP + 2) & 0xffff;
            return 11;
        }
        return 5;
    }

    int I_RST() {
        internalRefreshCycles(1);
        pushWord(PC);
        PC = lastOpcode & 0x38;
        memptr = PC;
        return 11;
    }

    int I_ADD_A_B() {
        return I_ADD_A(regs[REG_B]);
    }

    int I_ADD_A_C() {
        return I_ADD_A(regs[REG_C]);
    }

    int I_ADD_A_D() {
        return I_ADD_A(regs[REG_D]);
    }

    int I_ADD_A_E() {
        return I_ADD_A(regs[REG_E]);
    }

    int I_ADD_A_H() {
        return I_ADD_A(regs[REG_H]);
    }

    int I_ADD_A_IXH() {
        return I_ADD_A(IX >>> 8) + 4;
    }

    int I_ADD_A_IYH() {
        return I_ADD_A(IY >>> 8) + 4;
    }

    int I_ADD_A_L() {
        return I_ADD_A(regs[REG_L]);
    }

    int I_ADD_A_IXL() {
        return I_ADD_A(IX & 0xFF) + 4;
    }

    int I_ADD_A_IYL() {
        return I_ADD_A(IY & 0xFF) + 4;
    }

    int I_ADD_A_REF_HL() {
        return I_ADD_A(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_ADD_A_REF_IX_D() {
        return I_ADD_A_REF_XY_D(IX);
    }

    int I_ADD_A_REF_IY_D() {
        return I_ADD_A_REF_XY_D(IY);
    }

    int I_ADD_A_A() {
        return I_ADD_A(regs[REG_A]);
    }

    int I_ADD_A(int value) {
        int oldA = regs[REG_A];
        int sum = (oldA + value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_ADD_A_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        int oldA = regs[REG_A];
        int sum = (oldA + value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }


    int I_ADC_A_B() {
        return I_ADC_A(regs[REG_B]);
    }

    int I_ADC_A_C() {
        return I_ADC_A(regs[REG_C]);
    }

    int I_ADC_A_D() {
        return I_ADC_A(regs[REG_D]);
    }

    int I_ADC_A_E() {
        return I_ADC_A(regs[REG_E]);
    }

    int I_ADC_A_H() {
        return I_ADC_A(regs[REG_H]);
    }

    int I_ADC_A_IXH() {
        return I_ADC_A(IX >>> 8) + 4;
    }

    int I_ADC_A_IYH() {
        return I_ADC_A(IY >>> 8) + 4;
    }

    int I_ADC_A_L() {
        return I_ADC_A(regs[REG_L]);
    }

    int I_ADC_A_IXL() {
        return I_ADC_A(IX & 0xFF) + 4;
    }

    int I_ADC_A_IYL() {
        return I_ADC_A(IY & 0xFF) + 4;
    }

    int I_ADC_A_REF_HL() {
        return I_ADC_A(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_ADC_A_REF_IX_D() {
        return I_ADC_A_REF_XY_D(IX);
    }

    int I_ADC_A_REF_IY_D() {
        return I_ADC_A_REF_XY_D(IY);
    }

    int I_ADC_A_A() {
        return I_ADC_A(regs[REG_A]);
    }

    int I_ADC_A(int value) {
        int oldA = regs[REG_A];
        int sum = (oldA + value + (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_ADC_A_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        int oldA = regs[REG_A];
        int sum = (oldA + value + (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_SUB_B() {
        return I_SUB(regs[REG_B]);
    }

    int I_SUB_C() {
        return I_SUB(regs[REG_C]);
    }

    int I_SUB_D() {
        return I_SUB(regs[REG_D]);
    }

    int I_SUB_E() {
        return I_SUB(regs[REG_E]);
    }

    int I_SUB_H() {
        return I_SUB(regs[REG_H]);
    }

    int I_SUB_IXH() {
        return I_SUB(IX >>> 8) + 4;
    }

    int I_SUB_IYH() {
        return I_SUB(IY >>> 8) + 4;
    }

    int I_SUB_L() {
        return I_SUB(regs[REG_L]);
    }

    int I_SUB_IXL() {
        return I_SUB(IX & 0xFF) + 4;
    }

    int I_SUB_IYL() {
        return I_SUB(IY & 0xFF) + 4;
    }

    int I_SUB_REF_HL() {
        return I_SUB(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_SUB_REF_IX_D() {
        return I_SUB_REF_XY_D(IX);
    }

    int I_SUB_REF_IY_D() {
        return I_SUB_REF_XY_D(IY);
    }

    int I_SUB_A() {
        return I_SUB(regs[REG_A]);
    }

    int I_SUB(int value) {
        int oldA = regs[REG_A];
        int sum = (oldA - value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SUB[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_SUB_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        int oldA = regs[REG_A];
        int sum = (oldA - value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SUB[regs[REG_A]] | TABLE_CHP[sum ^ value ^ oldA] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_SBC_A_B() {
        return I_SBC_A(regs[REG_B]);
    }

    int I_SBC_A_C() {
        return I_SBC_A(regs[REG_C]);
    }

    int I_SBC_A_D() {
        return I_SBC_A(regs[REG_D]);
    }

    int I_SBC_A_E() {
        return I_SBC_A(regs[REG_E]);
    }

    int I_SBC_A_H() {
        return I_SBC_A(regs[REG_H]);
    }

    int I_SBC_A_IXH() {
        return I_SBC_A(IX >>> 8) + 4;
    }

    int I_SBC_A_IYH() {
        return I_SBC_A(IY >>> 8) + 4;
    }

    int I_SBC_A_L() {
        return I_SBC_A(regs[REG_L]);
    }

    int I_SBC_A_IXL() {
        return I_SBC_A(IX & 0xFF) + 4;
    }

    int I_SBC_A_IYL() {
        return I_SBC_A(IY & 0xFF) + 4;
    }

    int I_SBC_A_REF_HL() {
        return I_SBC_A(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_SBC_A_REF_IX_D() {
        return I_SBC_A_REF_XY_D(IX);
    }

    int I_SBC_A_REF_IY_D() {
        return I_SBC_A_REF_XY_D(IY);
    }

    int I_SBC_A_A() {
        return I_SBC_A(regs[REG_A]);
    }

    int I_SBC_A(int value) {
        int oldA = regs[REG_A];
        int sum = (oldA - value - (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SUB[regs[REG_A]] | TABLE_CHP[sum ^ value ^ oldA] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_SBC_A_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        int oldA = regs[REG_A];
        int sum = (oldA - value - (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SUB[regs[REG_A]] | TABLE_CHP[sum ^ value ^ oldA] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_AND_B() {
        return I_AND(regs[REG_B]);
    }

    int I_AND_C() {
        return I_AND(regs[REG_C]);
    }

    int I_AND_D() {
        return I_AND(regs[REG_D]);
    }

    int I_AND_E() {
        return I_AND(regs[REG_E]);
    }

    int I_AND_H() {
        return I_AND(regs[REG_H]);
    }

    int I_AND_IXH() {
        return I_AND(IX >>> 8) + 4; // TODO: not Q
    }

    int I_AND_IYH() {
        return I_AND(IY >>> 8) + 4; // TODO: not Q
    }

    int I_AND_L() {
        return I_AND(regs[REG_L]);
    }

    int I_AND_IXL() {
        return I_AND(IX & 0xFF) + 4; // TODO: not Q
    }

    int I_AND_IYL() {
        return I_AND(IY & 0xFF) + 4; // TODO: not Q
    }

    int I_AND_REF_HL() {
        return I_AND(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_AND_REF_IX_D() {
        return I_AND_REF_XY_D(IX);
    }

    int I_AND_REF_IY_D() {
        return I_AND_REF_XY_D(IY);
    }

    int I_AND_A() {
        return I_AND(regs[REG_A]);
    }

    int I_AND(int value) {
        regs[REG_A] = regs[REG_A] & value;
        flags = TABLE_SZ[regs[REG_A]] | FLAG_H | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_AND_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        regs[REG_A] = (regs[REG_A] & value) & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | FLAG_H | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_XOR_B() {
        return I_XOR(regs[REG_B]);
    }

    int I_XOR_C() {
        return I_XOR(regs[REG_C]);
    }

    int I_XOR_D() {
        return I_XOR(regs[REG_D]);
    }

    int I_XOR_E() {
        return I_XOR(regs[REG_E]);
    }

    int I_XOR_H() {
        return I_XOR(regs[REG_H]);
    }

    int I_XOR_IXH() {
        return I_XOR(IX >>> 8) + 4; // TODO: not Q
    }

    int I_XOR_IYH() {
        return I_XOR(IY >>> 8) + 4; // TODO: not Q
    }

    int I_XOR_L() {
        return I_XOR(regs[REG_L]);
    }

    int I_XOR_IXL() {
        return I_XOR(IX & 0xFF) + 4; // TODO: not Q
    }

    int I_XOR_IYL() {
        return I_XOR(IY & 0xFF) + 4; // TODO: not Q
    }

    int I_XOR_REF_HL() {
        return I_XOR(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_XOR_REF_IX_D() {
        return I_XOR_REF_XY_D(IX);
    }

    int I_XOR_REF_IY_D() {
        return I_XOR_REF_XY_D(IY);
    }

    int I_XOR_A() {
        return I_XOR(regs[REG_A]);
    }

    int I_XOR(int value) {
        regs[REG_A] = ((regs[REG_A] ^ value) & 0xff);
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_XOR_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        byte value = dataMemory.read(address);
        regs[REG_A] = ((regs[REG_A] ^ value) & 0xff);
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_OR_B() {
        return I_OR(regs[REG_B]);
    }

    int I_OR_C() {
        return I_OR(regs[REG_C]);
    }

    int I_OR_D() {
        return I_OR(regs[REG_D]);
    }

    int I_OR_E() {
        return I_OR(regs[REG_E]);
    }

    int I_OR_H() {
        return I_OR(regs[REG_H]);
    }

    int I_OR_IXH() {
        return I_OR(IX >>> 8) + 4;
    }

    int I_OR_IXL() {
        return I_OR(IX & 0xFF) + 4;
    }

    int I_OR_L() {
        return I_OR(regs[REG_L]);
    }

    int I_OR_IYH() {
        return I_OR(IY >>> 8) + 4;
    }

    int I_OR_IYL() {
        return I_OR(IY & 0xFF) + 4;
    }

    int I_OR_REF_HL() {
        return I_OR(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_OR_REF_IX_D() {
        return I_OR_REF_XY_D(IX);
    }

    int I_OR_REF_IY_D() {
        return I_OR_REF_XY_D(IY);
    }

    int I_OR_A() {
        return I_OR(regs[REG_A]);
    }

    int I_OR(int value) {
        regs[REG_A] = (regs[REG_A] | value) & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_OR_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        byte value = dataMemory.read(address);
        regs[REG_A] = ((regs[REG_A] | value) & 0xff);
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 19;
    }

    int I_CP_B() {
        return I_CP_R(regs[REG_B]);
    }

    int I_CP_C() {
        return I_CP_R(regs[REG_C]);
    }

    int I_CP_D() {
        return I_CP_R(regs[REG_D]);
    }

    int I_CP_E() {
        return I_CP_R(regs[REG_E]);
    }

    int I_CP_H() {
        return I_CP_R(regs[REG_H]);
    }

    int I_CP_IXH() {
        return I_CP_R(IX >>> 8) + 4;
    }

    int I_CP_IYH() {
        return I_CP_R(IY >>> 8) + 4;
    }

    int I_CP_L() {
        return I_CP_R(regs[REG_L]);
    }

    int I_CP_IXL() {
        return I_CP_R(IX & 0xFF) + 4;
    }

    int I_CP_IYL() {
        return I_CP_R(IY & 0xFF) + 4;
    }

    int I_CP_REF_HL() {
        return I_CP_R(dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF) + 3;
    }

    int I_CP_REF_IX_D() {
        return I_CP_REF_XY_D(IX);
    }

    int I_CP_REF_IY_D() {
        return I_CP_REF_XY_D(IY);
    }

    int I_CP_A() {
        return I_CP_R(regs[REG_A]);
    }

    int I_CP_R(int value) {
        int oldA = regs[REG_A];
        int sum = (oldA - value) & 0x1FF;
        int result = sum & 0xFF;
        // F5 and F3 flags are set from the subtrahend instead of from the result.
        flags = TABLE_SUB[result] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[value];
        Q = flags;
        return 4;
    }

    int I_CP_REF_XY_D(int xy) {
        int address = indexedAddress(xy);
        int value = dataMemory.read(address) & 0xFF;
        int sum = (regs[REG_A] - value) & 0x1FF;
        int result = sum & 0xFF;
        flags = TABLE_SUB[result] | (TABLE_CHP[sum ^ value ^ regs[REG_A]]) | TABLE_XY[value];
        Q = flags;
        return 19;
    }

    int I_ADD_A_N() {
        int value = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        int oldA = regs[REG_A];
        int sum = (oldA + value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_ADC_A_N() {
        int value = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        int oldA = regs[REG_A];
        int sum = (oldA + value + (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (TABLE_CHP[sum ^ value ^ oldA]) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_SBC_A_N() {
        int value = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        int oldA = regs[REG_A];
        int sum = (oldA - value - (flags & FLAG_C)) & 0x1FF;
        regs[REG_A] = sum & 0xFF;
        flags = TABLE_SUB[regs[REG_A]] | TABLE_CHP[sum ^ value ^ oldA] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_AND_N() {
        int tmp = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] = (regs[REG_A] & tmp) & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | FLAG_H | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_XOR_N() {
        int tmp = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] = ((regs[REG_A] ^ tmp) & 0xFF);
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_OR_N() {
        int tmp = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] = (regs[REG_A] | tmp) & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_CP_N() {
        int value = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        int oldA = regs[REG_A];
        int sum = (oldA - value) & 0x1FF;
        int result = sum & 0xFF;
        flags = (TABLE_SUB[result] | (TABLE_CHP[sum ^ value ^ oldA])) | TABLE_XY[value];
        Q = flags;
        return 7;
    }

    int I_RLCA() {
        regs[REG_A] = TABLE_RLCA[regs[REG_A]];
        flags = (flags & FLAG_SZP) | (regs[REG_A] & (FLAG_X | FLAG_Y | FLAG_C));
        Q = flags;
        return 4;
    }

    int I_EX_AF_AFF() {
        regs[REG_A] ^= regs2[REG_A];
        regs2[REG_A] ^= regs[REG_A];
        regs[REG_A] ^= regs2[REG_A];
        flags ^= flags2;
        flags2 ^= flags;
        flags ^= flags2;
        return 4;
    }

    int I_LD_A_REF_BC() {
        int bc = regs[REG_B] << 8 | regs[REG_C];
        regs[REG_A] = dataMemory.read(bc) & 0xFF;
        memptr = (bc + 1) & 0xFFFF;
        return 7;
    }

    int I_RRCA() {
        flags = (flags & FLAG_SZP) | (regs[REG_A] & FLAG_C);
        regs[REG_A] = TABLE_RRCA[regs[REG_A]];
        flags |= TABLE_XY[regs[REG_A]];
        Q = flags;
        return 4;
    }

    int I_DJNZ() {
        internalRefreshCycles(1);
        byte addr = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_B] = (regs[REG_B] - 1) & 0xFF;
        if (regs[REG_B] != 0) {
            jumpRelative(addr);
            return 13;
        }
        return 8;
    }

    int I_LD_REF_DE_A() {
        int de = regs[REG_D] << 8 | regs[REG_E];
        memory.write(de, (byte) regs[REG_A]);
        memptr = (regs[REG_A] << 8) | ((de + 1) & 0xFF);
        return 7;
    }

    int I_RLA() {
        int res = ((regs[REG_A] << 1) | (flags & FLAG_C)) & 0xFF;
        int flagC = ((regs[REG_A] & 0x80) == 0x80) ? FLAG_C : 0;
        regs[REG_A] = res;
        flags = (flags & FLAG_SZP) | flagC | TABLE_XY[res];
        Q = flags;
        return 4;
    }

    int I_LD_A_REF_DE() {
        int de = regs[REG_D] << 8 | regs[REG_E];
        regs[REG_A] = dataMemory.read(de) & 0xFF;
        memptr = (de + 1) & 0xFFFF;
        return 7;
    }

    int I_RRA() {
        int res = ((regs[REG_A] >>> 1) | (flags << 7)) & 0xFF;
        int flagC = regs[REG_A] & FLAG_C;
        flags = (flags & FLAG_SZP) | flagC | TABLE_XY[res];
        Q = flags;
        regs[REG_A] = res;
        return 4;
    }

    int I_DAA() {
        // The following algorithm is from comp.sys.sinclair's FAQ.
        int c, d;

        int a = regs[REG_A];
        if (a > 0x99 || ((flags & FLAG_C) != 0)) {
            c = FLAG_C;
            d = 0x60;
        } else {
            c = d = 0;
        }

        if ((a & 0x0f) > 0x09 || ((flags & FLAG_H) != 0)) {
            d += 0x06;
        }

        regs[REG_A] = ((flags & FLAG_N) != 0 ? regs[REG_A] - d : regs[REG_A] + d) & 0xFF;
        flags = TABLE_SZ[regs[REG_A]]
                | PARITY_TABLE[regs[REG_A]]
                | TABLE_XY[regs[REG_A]]
                | ((regs[REG_A] ^ a) & FLAG_H)
                | (flags & FLAG_N)
                | c;
        Q = flags;
        return 4;
    }

    int I_CPL() {
        regs[REG_A] = (~regs[REG_A]) & 0xFF;
        flags = (flags & (FLAG_SZP | FLAG_C))
                | FLAG_H | FLAG_N
                | (regs[REG_A] & FLAG_XY);
        Q = flags;
        return 4;
    }

    int I_SCF() {
        flags = (flags & FLAG_SZP) | (((lastQ ^ flags) | regs[REG_A]) & FLAG_XY) | FLAG_C;
        Q = flags;
        return 4;
    }

    int I_CCF() {
        flags = (flags & FLAG_SZP)
                | ((flags & FLAG_C) == 0 ? FLAG_C : FLAG_H)
                | (((lastQ ^ flags) | regs[REG_A]) & FLAG_XY);
        Q = flags;
        return 4;
    }

    int I_RET() {
        PC = readWord(SP);
        memptr = PC;
        SP = (SP + 2) & 0xFFFF;
        return 10;
    }

    int I_EXX() {
        // https://www.baeldung.com/java-swap-two-variables
        regs[REG_B] ^= regs2[REG_B];
        regs2[REG_B] ^= regs[REG_B];
        regs[REG_B] ^= regs2[REG_B];

        regs[REG_C] ^= regs2[REG_C];
        regs2[REG_C] ^= regs[REG_C];
        regs[REG_C] ^= regs2[REG_C];

        regs[REG_D] ^= regs2[REG_D];
        regs2[REG_D] ^= regs[REG_D];
        regs[REG_D] ^= regs2[REG_D];

        regs[REG_E] ^= regs2[REG_E];
        regs2[REG_E] ^= regs[REG_E];
        regs[REG_E] ^= regs2[REG_E];

        regs[REG_H] ^= regs2[REG_H];
        regs2[REG_H] ^= regs[REG_H];
        regs[REG_H] ^= regs2[REG_H];

        regs[REG_L] ^= regs2[REG_L];
        regs2[REG_L] ^= regs[REG_L];
        regs[REG_L] ^= regs2[REG_L];
        return 4;
    }

    int I_EX_REF_SP_HL() {
        int hl = swapStackTop((regs[REG_H] << 8) | regs[REG_L]);
        regs[REG_H] = hl >>> 8;
        regs[REG_L] = hl & 0xFF;
        return 19;
    }

    int I_JP_REF_HL() {
        PC = ((regs[REG_H] << 8) | regs[REG_L]);
        return 4;
    }

    int I_EX_DE_HL() {
        regs[REG_D] ^= regs[REG_H];
        regs[REG_H] ^= regs[REG_D];
        regs[REG_D] ^= regs[REG_H];

        regs[REG_E] ^= regs[REG_L];
        regs[REG_L] ^= regs[REG_E];
        regs[REG_E] ^= regs[REG_L];
        return 4;
    }

    int I_DI() {
        IFF[0] = IFF[1] = false;
        return 4;
    }

    int I_LD_SP_HL() {
        internalRefreshCycles(2);
        SP = ((regs[REG_H] << 8) | regs[REG_L]);
        return 6;
    }

    int I_EI() {
        // https://www.smspower.org/forums/2511-LDILDIRLDDLDDRCRCInZEXALL
        // interrupts are not allowed until after the *next* instruction after EI.
        // This is used to prevent interrupts from occurring between an EI/RETI pair used at the end of interrupt handlers.
        interruptSkip = true;
        IFF[0] = IFF[1] = true;
        return 4;
    }

    int I_IN_B_REF_C() {
        return I_IN_R_REF_C(REG_B);
    }

    int I_IN_C_REF_C() {
        return I_IN_R_REF_C(REG_C);
    }

    int I_IN_D_REF_C() {
        return I_IN_R_REF_C(REG_D);
    }

    int I_IN_E_REF_C() {
        return I_IN_R_REF_C(REG_E);
    }

    int I_IN_H_REF_C() {
        return I_IN_R_REF_C(REG_H);
    }

    int I_IN_L_REF_C() {
        return I_IN_R_REF_C(REG_L);
    }

    int I_IN_A_REF_C() {
        return I_IN_R_REF_C(REG_A);
    }

    int I_IN_R_REF_C(int reg) {
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        memptr = (bc + 1) & 0xFFFF;
        int tmp = cpu.readPort(bc);
        regs[reg] = tmp;
        flags = TABLE_SZ[tmp] | TABLE_XY[tmp] | PARITY_TABLE[tmp] | (flags & FLAG_C);
        Q = flags;
        return 12;
    }


    int I_OUT_REF_C_B() {
        return I_OUT_REF_C_R(regs[REG_B]);
    }
    int I_OUT_REF_C_C() {
        return I_OUT_REF_C_R(regs[REG_C]);
    }
    int I_OUT_REF_C_D() {
        return I_OUT_REF_C_R(regs[REG_D]);
    }
    int I_OUT_REF_C_E() {
        return I_OUT_REF_C_R(regs[REG_E]);
    }
    int I_OUT_REF_C_H() {
        return I_OUT_REF_C_R(regs[REG_H]);
    }
    int I_OUT_REF_C_L() {
        return I_OUT_REF_C_R(regs[REG_L]);
    }
    int I_OUT_REF_C_A() {
        return I_OUT_REF_C_R(regs[REG_A]);
    }
    int I_OUT_REF_C_R(int reg) {
        memptr = (regs[REG_B] << 8) | regs[REG_C];
        cpu.writePort(memptr, (byte) reg);
        memptr++;
        return 12;
    }


    int I_SBC_HL_RP() {
        internalRefreshCycles(7);
        int rp = getpair((lastOpcode >>> 4) & 0x03);
        int hl = ((regs[REG_H] << 8) | regs[REG_L]) & 0xFFFF;
        memptr = (hl + 1) & 0xFFFF;
        int res = hl - rp - (flags & FLAG_C);

        flags = (((hl ^ res ^ rp) >>> 8) & FLAG_H) | FLAG_N |
                ((res >>> 16) & FLAG_C) |
                ((res >>> 8) & (FLAG_S | FLAG_Y | FLAG_X)) |
                (((res & 0xFFFF) != 0) ? 0 : FLAG_Z) |
                (((rp ^ hl) & (hl ^ res) & 0x8000) >>> 13);
        Q = flags;

        regs[REG_H] = (res >>> 8) & 0xFF;
        regs[REG_L] = res & 0xFF;
        return 15;
    }

    int I_ADC_HL_RP() {
        internalRefreshCycles(7);
        int rp = getpair((lastOpcode >>> 4) & 0x03);
        int hl = (regs[REG_H] << 8 | regs[REG_L]) & 0xFFFF;
        memptr = (hl + 1) & 0xFFFF;
        int res = hl + rp + (flags & FLAG_C);

        flags = (((hl ^ res ^ rp) >>> 8) & FLAG_H) |
                ((res >>> 16) & FLAG_C) |
                ((res >>> 8) & (FLAG_S | FLAG_Y | FLAG_X)) |
                (((res & 0xFFFF) != 0) ? 0 : FLAG_Z) |
                (((rp ^ hl ^ 0x8000) & (rp ^ res) & 0x8000) >>> 13);
        Q = flags;

        regs[REG_H] = (res >>> 8) & 0xFF;
        regs[REG_L] = (res & 0xFF);
        return 15;
    }

    int I_NEG() {
        int v = regs[REG_A];
        regs[REG_A] = 0;
        return I_SUB(v) + 4;
    }

    int I_RETN() {
        IFF[0] = IFF[1];
        PC = readWord(SP);
        memptr = PC;
        SP = (SP + 2) & 0xffff;
        return 14;
    }

    int I_IM_0() {
        interruptMode = 0;
        return 8;
    }

    int I_LD_I_A() {
        internalRefreshCycles(1);
        I = regs[REG_A];
        return 9;
    }

    int I_RETI() {
        IFF[0] = IFF[1];
        PC = readWord(SP);
        memptr = PC;
        SP = (SP + 2) & 0xffff;
        return 14;
    }

    int I_LD_R_A() {
        internalRefreshCycles(1);
        R = regs[REG_A];
        return 9;
    }

    int I_IM_1() {
        interruptMode = 1;
        return 8;
    }

    int I_IM_2() {
        interruptMode = 2;
        return 8;
    }

    int I_LD_A_I() {
        internalRefreshCycles(1);
        iff2Read = true;
        regs[REG_A] = I & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (IFF[1] ? FLAG_PV : 0) | (flags & FLAG_C) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 9;
    }

    int I_LD_A_R() {
        internalRefreshCycles(1);
        iff2Read = true;
        regs[REG_A] = R & 0xFF;
        flags = TABLE_SZ[regs[REG_A]] | (IFF[1] ? FLAG_PV : 0) | (flags & FLAG_C) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 9;
    }

    int I_RRD() {
        int regA = regs[REG_A] & 0x0F;
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        memptr = (hl + 1) & 0xFFFF;
        int value = dataMemory.read(hl);
        internalCycles(hl, 4);
        regs[REG_A] = ((regs[REG_A] & 0xF0) | (value & 0x0F));
        value = ((value >>> 4) & 0x0F) | (regA << 4);
        memory.write(hl, (byte) (value & 0xff));
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | (flags & FLAG_C) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 18;
    }

    int I_RLD() {
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int value = dataMemory.read(hl);
        internalCycles(hl, 4);
        memptr = (hl + 1) & 0xFFFF;
        int tmp1 = (value >>> 4) & 0x0F;
        value = ((value << 4) & 0xF0) | (regs[REG_A] & 0x0F);
        regs[REG_A] = ((regs[REG_A] & 0xF0) | tmp1);
        memory.write((regs[REG_H] << 8) | regs[REG_L], (byte) (value & 0xff));
        flags = TABLE_SZ[regs[REG_A]] | PARITY_TABLE[regs[REG_A]] | (flags & FLAG_C) | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 18;
    }

    int I_IN_REF_C() {
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        memptr = (bc + 1) & 0xFFFF;
        int io = cpu.readPort(bc);
        flags = TABLE_SZ[io] | PARITY_TABLE[io] | (flags & FLAG_C) | TABLE_XY[io];
        Q = flags;
        return 12;
    }

    int I_OUT_REF_C_0() {
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        memptr = (bc + 1) & 0xFFFF;
        cpu.writePort(bc, (byte) 0);
        return 12;
    }

    int I_CPI() {
        int a = regs[REG_A];
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;
        int n = dataMemory.read(hl) & 0xFF;
        internalCycles(hl++, 5);
        int z = a - n;

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int f = (a ^ n ^ z) & FLAG_H;
        n = z - (f >> 4);
        f |= (n << 4) & FLAG_Y;
        f |= n & FLAG_X;
        f |= TABLE_SZ[z & 0xFF];
        f |= (bc != 0) ? FLAG_PV : 0;
        flags = f | FLAG_N | (flags & FLAG_C);
        Q = flags;
        memptr = (memptr + 1) & 0xFFFF;
        return 16;
    }

    int I_CPIR() {
        int a = regs[REG_A];
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;
        int n = dataMemory.read(hl) & 0xFF;
        internalCycles(hl++, 5);
        int z = a - n;

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int f = (a ^ n ^ z) & FLAG_H;
        n = z - (f >> 4);
        f |= (n << 4) & FLAG_Y;
        f |= n & FLAG_X;
        f |= TABLE_SZ[z & 0xFF];
        f |= (bc != 0) ? FLAG_PV : 0;
        flags = f | FLAG_N | (flags & FLAG_C);
        Q = flags;
        memptr = (memptr + 1) & 0xFFFF;

        if (bc != 0 && (z != 0)) {
            PC = (PC - 2) & 0xFFFF;
            memptr = (PC + 1) & 0xFFFF;
            flags = ((flags & (~FLAG_XY)) | ((PC >>> 8) & FLAG_XY)) & 0xFF;
            Q = flags;
            internalCycles((hl - 1) & 0xFFFF, 5);
            return 21;
        }
        return 16;
    }

    int I_CPD() {
        int a = regs[REG_A];
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;

        int n = dataMemory.read(hl) & 0xFF;
        internalCycles(hl--, 5);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int z = a - n;
        int f = (a ^ n ^ z) & FLAG_H;
        n = z - (f >>> 4);
        f |= (n << 4) & FLAG_Y;
        f |= n & FLAG_X;
        f |= TABLE_SZ[z & 0xFF];
        f |= (bc != 0) ? FLAG_PV : 0;
        flags = f | FLAG_N | (flags & FLAG_C);
        Q = flags;
        memptr = (memptr - 1) & 0xFFFF;
        return 16;
    }

    int I_CPDR() {
        int a = regs[REG_A];
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;

        int n = dataMemory.read(hl) & 0xFF;
        internalCycles(hl--, 5);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int z = a - n;
        int f = (a ^ n ^ z) & FLAG_H;
        n = z - (f >>> 4);
        f |= (n << 4) & FLAG_Y;
        f |= n & FLAG_X;
        f |= TABLE_SZ[z & 0xFF];
        f |= (bc != 0) ? FLAG_PV : 0;
        flags = f | FLAG_N | (flags & FLAG_C);
        Q = flags;
        memptr = (memptr - 1) & 0xFFFF;

        if (bc != 0 && (z != 0)) {
            PC = (PC - 2) & 0xFFFF;
            memptr = (PC + 1) & 0xFFFF;
            flags = ((flags & (~FLAG_XY)) | ((PC >>> 8) & FLAG_XY)) & 0xFF;
            Q = flags;
            internalCycles((hl + 1) & 0xFFFF, 5);
            return 21;
        }
        return 16;
    }

    int I_LDD() {
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int de = (regs[REG_D] << 8) | regs[REG_E];

        byte io = dataMemory.read(hl--);
        memory.write(de, io);
        internalCycles(de--, 2);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_D] = (de >>> 8) & 0xFF;
        regs[REG_E] = de & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int result = regs[REG_A] + io;

        flags = (flags & FLAG_SZC) |
                ((result << 4) & FLAG_Y) | (result & FLAG_X) | (bc != 0 ? FLAG_PV : 0);
        Q = flags;
        return 16;
    }

    int I_LDDR() {
        int bc = (((regs[REG_B] << 8) | regs[REG_C]) - 1) & 0xFFFF;
        int de = (regs[REG_D] << 8) | regs[REG_E];
        int hl = (regs[REG_H] << 8) | regs[REG_L];

        byte io = dataMemory.read(hl--);
        memory.write(de, io);
        internalCycles(de--, 2);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_D] = (de >>> 8) & 0xFF;
        regs[REG_E] = de & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int result = regs[REG_A] + io;

        flags = (flags & FLAG_SZC) |
                ((result << 4) & FLAG_Y) | (result & FLAG_X) | (bc != 0 ? FLAG_PV : 0);
        Q = flags;

        // https://github.com/hoglet67/Z80Decoder/wiki/Undocumented-Flags#interrupted-block-instructions
        if (bc != 0) {
            PC = (PC - 2) & 0xFFFF;
            memptr = (PC + 1) & 0xFFFF;
            flags = ((flags & (~FLAG_XY)) | ((PC >>> 8) & FLAG_XY)) & 0xFF;
            Q = flags;
            internalCycles((de + 1) & 0xFFFF, 5);
            return 21;
        }
        return 16;
    }

    int I_LDI() {
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int de = (regs[REG_D] << 8) | regs[REG_E];

        byte io = dataMemory.read(hl++);
        memory.write(de, io);
        internalCycles(de++, 2);

        bc = (bc - 1) & 0xFFFF;

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_D] = (de >>> 8) & 0xFF;
        regs[REG_E] = de & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int result = regs[REG_A] + (io & 0xFF);

        flags = (flags & FLAG_SZC) |
                ((result << 4) & FLAG_Y) | (result & FLAG_X) | (bc != 0 ? FLAG_PV : 0);
        Q = flags;
        return 16;
    }

    int I_LDIR() {
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        int de = (regs[REG_D] << 8) | regs[REG_E];
        int hl = (regs[REG_H] << 8) | regs[REG_L];

        byte io = dataMemory.read(hl++);
        memory.write(de, io);
        internalCycles(de++, 2);

        bc = (bc - 1) & 0xFFFF;

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_D] = (de >>> 8) & 0xFF;
        regs[REG_E] = de & 0xFF;
        regs[REG_B] = (bc >>> 8) & 0xFF;
        regs[REG_C] = bc & 0xFF;

        int result = regs[REG_A] + (io & 0xFF);

        flags = (flags & FLAG_SZC) |
                ((result << 4) & FLAG_Y) | (result & FLAG_X) | (bc != 0 ? FLAG_PV : 0);
        Q = flags;

        // https://github.com/hoglet67/Z80Decoder/wiki/Undocumented-Flags#interrupted-block-instructions
        if (bc != 0) {
            PC = (PC - 2) & 0xFFFF;
            memptr = (PC + 1) & 0xFFFF;
            flags = (flags & (~FLAG_XY) | ((PC >>> 8) & FLAG_XY)) & 0xFF;
            Q = flags;
            internalCycles((de - 1) & 0xFFFF, 5);
            return 21;
        }
        return 16;
    }

    int I_INI() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        byte io = (byte) cpu.readPort(bc);
        memory.write(hl++, io);

        int decB = (regs[REG_B] - 1) & 0xFF;
        regs[REG_B] = decB;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;

        // from zxpoly
        int tmp = (io + regs[REG_C] + 1) & 0xFF;
        flags = ((io & 0x80) >>> 6) // N
                | (tmp < (io & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (bc + 1) & 0xFFFF;
        return 16;
    }

    int I_INIR() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        byte io = (byte) cpu.readPort(bc);
        memory.write(hl++, io);

        int decB = (regs[REG_B] - 1) & 0xFF;
        regs[REG_B] = decB;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;

        // from zxpoly
        int tmp = (io + regs[REG_C] + 1) & 0xFF;
        flags = ((io & 0x80) >>> 6) // N
                | (tmp < (io & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (bc + 1) & 0xFFFF;

        if (decB == 0) {
            return 16;
        }
        PC = (PC - 2) & 0xFFFF;
        memptr = (PC + 1) & 0xFFFF;
        flags = ((flags & ~FLAG_XY) | ((PC >>> 8) & FLAG_XY)) & 0xFF;

        int flagP = flags & FLAG_PV;
        int flagH = flags & FLAG_H;

        if ((flags & FLAG_C) == FLAG_C) {
            if ((io & 0x80) == 0) {
                flagP = flagP ^ PARITY_TABLE[(decB + 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0x0F ? FLAG_H : 0;
            } else {
                flagP = flagP ^ PARITY_TABLE[(decB - 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0 ? FLAG_H : 0;
            }
        } else {
            flagP = flagP ^ PARITY_TABLE[decB & 0x07] ^ FLAG_PV;
        }
        flags = ((flags & ~(FLAG_PV | FLAG_H)) | flagP | flagH) & 0xFF;
        Q = flags;
        internalCycles((hl - 1) & 0xFFFF, 5);
        return 21;
    }

    int I_IND() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        byte io = (byte) cpu.readPort(bc);
        memory.write(hl--, io);

        int decB = (regs[REG_B] - 1) & 0xFF;
        regs[REG_B] = decB;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;

        // from zxpoly
        int tmp = (io + regs[REG_C] - 1) & 0xFF;
        flags = ((io & 0x80) >>> 6) // N
                | (tmp < (io & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (bc - 1) & 0xFFFF;
        return 16;
    }

    int I_INDR() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        int bc = (regs[REG_B] << 8) | regs[REG_C];
        byte io = (byte) cpu.readPort(bc);
        memory.write(hl--, io);

        int decB = (regs[REG_B] - 1) & 0xFF;
        regs[REG_B] = decB;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;

        // from zxpoly
        int tmp = (io + regs[REG_C] - 1) & 0xFF;
        flags = ((io & 0x80) >>> 6) // N
                | (tmp < (io & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (bc - 1) & 0xFFFF;

        if (decB == 0) {
            return 16;
        }
        PC = (PC - 2) & 0xFFFF;
        memptr = (PC + 1) & 0xFFFF;
        flags = ((flags & ~FLAG_XY) | ((PC >>> 8) & FLAG_XY)) & 0xFF;

        int flagP = flags & FLAG_PV;
        int flagH = flags & FLAG_H;

        if ((flags & FLAG_C) == FLAG_C) {
            if ((io & 0x80) == 0) {
                flagP = flagP ^ PARITY_TABLE[(decB + 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0x0F ? FLAG_H : 0;
            } else {
                flagP = flagP ^ PARITY_TABLE[(decB - 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0 ? FLAG_H : 0;
            }
        } else {
            flagP = flagP ^ PARITY_TABLE[decB & 0x07] ^ FLAG_PV;
        }
        flags = ((flags & ~(FLAG_PV | FLAG_H)) | flagP | flagH) & 0xFF;
        Q = flags;
        internalCycles((hl + 1) & 0xFFFF, 5);
        return 21;
    }

    int I_OUTI() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        byte value = dataMemory.read(hl);
        int B = regs[REG_B];
        int decB = (B - 1) & 0xFF;

        cpu.writePort((decB << 8) | regs[REG_C], value);

        hl++;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = decB;
        memptr = (((decB << 8) | regs[REG_C]) + 1) & 0xFFFF;

        // from zxpoly
        int tmp = (value + regs[REG_L]) & 0xFF;
        flags = ((value & 0x80) >>> 6) // N
                | (tmp < (value & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[regs[REG_B]]
                | TABLE_XY[regs[REG_B]]
                | PARITY_TABLE[(tmp & 7) ^ decB];

        Q = flags;
        return 16;
    }

    int I_OTIR() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        byte value = dataMemory.read(hl);
        int B = regs[REG_B];
        int decB = (B - 1) & 0xFF;

        cpu.writePort((decB << 8) | regs[REG_C], value);

        hl++;
        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = decB;
        memptr = (((decB << 8) | regs[REG_C]) + 1) & 0xFFFF;

        // from zxpoly
        int tmp = (value + regs[REG_L]) & 0xFF;
        flags = ((value & 0x80) >>> 6) // N
                | (tmp < (value & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;

        if (decB == 0) {
            return 16;
        }
        PC = (PC - 2) & 0xFFFF;
        memptr = (PC + 1) & 0xFFFF;
        flags = (flags & ~FLAG_XY) | ((PC >>> 8) & FLAG_XY);

        int flagP = flags & FLAG_PV;
        int flagH = flags & FLAG_H;

        if ((flags & FLAG_C) == FLAG_C) {
            if ((value & 0x80) == 0) {
                flagP = flagP ^ PARITY_TABLE[(decB + 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0x0F ? FLAG_H : 0;
            } else {
                flagP = flagP ^ PARITY_TABLE[(decB - 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0 ? FLAG_H : 0;
            }
        } else {
            flagP = flagP ^ PARITY_TABLE[decB & 0x07] ^ FLAG_PV;
        }
        flags = ((flags & ~(FLAG_PV | FLAG_H)) | flagP | flagH);
        Q = flags;
        internalCycles((decB << 8) | regs[REG_C], 5);
        return 21;
    }

    int I_OUTD() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        byte value = dataMemory.read(hl--);
        int decB = (regs[REG_B] - 1) & 0xFF;

        cpu.writePort((decB << 8) | regs[REG_C], value);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = decB;

        // from zxpoly
        int tmp = (value + regs[REG_L]) & 0xFF;
        flags = ((value & 0x80) >>> 6) // N
                | (tmp < (value & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (((decB << 8) | regs[REG_C]) - 1) & 0xFFFF;
        return 16;
    }

    int I_OTDR() {
        internalRefreshCycles(1);
        int hl = (regs[REG_H] << 8) | regs[REG_L];
        byte value = dataMemory.read(hl--);
        int decB = (regs[REG_B] - 1) & 0xFF;

        cpu.writePort((decB << 8) | regs[REG_C], value);

        regs[REG_H] = (hl >>> 8) & 0xFF;
        regs[REG_L] = hl & 0xFF;
        regs[REG_B] = decB;

        // from zxpoly
        int tmp = (value + regs[REG_L]) & 0xFF;
        flags = ((value & 0x80) >>> 6) // N
                | (tmp < (value & 0xFF) ? (FLAG_H | FLAG_C) : 0)
                | TABLE_SZ[decB]
                | TABLE_XY[decB]
                | PARITY_TABLE[(tmp & 7) ^ decB];
        Q = flags;
        memptr = (((decB << 8) | regs[REG_C]) - 1) & 0xFFFF;

        if (decB == 0) {
            return 16;
        }
        PC = (PC - 2) & 0xFFFF;
        memptr = (PC + 1) & 0xFFFF;

        flags = ((flags & (~FLAG_XY)) | ((PC >>> 8) & FLAG_XY)) & 0xFF;

        int flagP = flags & FLAG_PV;
        int flagH = flags & FLAG_H;

        if ((flags & FLAG_C) == FLAG_C) {
            if ((value & 0x80) == 0) {
                flagP = flagP ^ PARITY_TABLE[(decB + 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0x0F ? FLAG_H : 0;
            } else {
                flagP = flagP ^ PARITY_TABLE[(decB - 1) & 0x7] ^ FLAG_PV;
                flagH = (decB & 0x0F) == 0 ? FLAG_H : 0;
            }
        } else {
            flagP = flagP ^ PARITY_TABLE[decB & 0x07] ^ FLAG_PV;
        }
        flags = ((flags & ~(FLAG_PV | FLAG_H)) | flagP | flagH) & 0xFF;
        Q = flags;
        internalCycles((decB << 8) | regs[REG_C], 5);
        return 21;
    }

    int I_LD_REF_NN_BC() {
        int addr = fetchWord();
        memptr = (addr + 1) & 0xFFFF;
        PC = (PC + 2) & 0xFFFF;
        writeWord(addr, (regs[REG_B] << 8) | regs[REG_C]);
        return 20;
    }

    int I_LD_REF_NN_DE() {
        int addr = fetchWord();
        memptr = (addr + 1) & 0xFFFF;
        PC = (PC + 2) & 0xFFFF;
        writeWord(addr, (regs[REG_D] << 8) | regs[REG_E]);
        return 20;
    }

    int I_LD_REF_NN_HL() {
        int addr = fetchWord();
        memptr = (addr + 1) & 0xFFFF;
        PC = (PC + 2) & 0xFFFF;
        writeWord(addr, (regs[REG_H] << 8) | regs[REG_L]);
        return 16;
    }

    int I_ED_LD_REF_NN_HL() {
        return I_LD_REF_NN_HL() + 4;
    }

    int I_LD_REF_NN_SP() {
        int addr = fetchWord();
        memptr = (addr + 1) & 0xFFFF;
        PC = (PC + 2) & 0xFFFF;
        writeWord(addr, SP);
        return 20;
    }

    int I_LD_REF_NN_A() {
        int addr = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        memptr = (regs[REG_A] << 8) | ((addr + 1) & 0xFF);
        //	Note for *BM1: MEMPTR_low = (addr + 1) & #FF,  MEMPTR_hi = 0
        memory.write(addr, (byte) regs[REG_A]);
        return 13;
    }

    int I_LD_REF_NN_IX() {
        return I_LD_REF_NN_XY(IX);
    }

    int I_LD_REF_NN_IY() {
        return I_LD_REF_NN_XY(IY);
    }

    int I_LD_REF_NN_XY(int xy) {
        int address = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        writeWord(address, xy);
        memptr = (address + 1) & 0xFFFF;
        return 20;
    }


    int I_LD_RP_REF_NN() {
        int addr = fetchWord();
        memptr = (addr + 1) & 0xFFFF;
        PC = (PC + 2) & 0xFFFF;

        int tmp1 = readWord(addr);
        putpair((lastOpcode >>> 4) & 3, tmp1);
        return 20;
    }

    int I_JR_CC_N() {
        byte offset = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;

        if (getCC1((lastOpcode >>> 3) & 3)) {
            jumpRelative(offset);
            return 12;
        }
        return 7;
    }

    int I_JR_N() {
        byte offset = memory.read(PC);
        PC = (PC + 1) & 0xFFFF;
        jumpRelative(offset);
        return 12;
    }

    int I_OUT_REF_N_A() {
        int port = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        memptr = (regs[REG_A] << 8) | ((port + 1) & 0xFF);
        //	Note for *BM1: MEMPTR_low = (port + 1) & #FF,  MEMPTR_hi = 0
        cpu.writePort((regs[REG_A] << 8) | port, (byte) regs[REG_A]);
        return 11;
    }

    int I_IN_A_REF_N() {
        int port = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;
        //_memPtr = (A << 8) + _memory.ReadByte(PC) + _memory.ReadByte(PC + 1) * 256 + 1;
        int aport = (regs[REG_A] << 8) | port;
        regs[REG_A] = cpu.readPort(aport);
        memptr = (aport + 1) & 0xFFFF;
        return 11;
    }

    int I_SUB_N() {
        int value = memory.read(PC) & 0xFF;
        PC = (PC + 1) & 0xFFFF;

        int oldA = regs[REG_A];
        int sum = (oldA - value) & 0x1FF;
        regs[REG_A] = sum & 0xFF;

        flags = TABLE_SUB[regs[REG_A]] | TABLE_CHP[sum ^ value ^ oldA] | TABLE_XY[regs[REG_A]];
        Q = flags;
        return 7;
    }

    int I_JP_CC_NN() {
        int addr = fetchWord();
        memptr = addr;
        PC = (PC + 2) & 0xFFFF;

        int tmp1 = (lastOpcode >>> 3) & 7;
        if ((flags & CONDITION[tmp1]) == CONDITION_VALUES[tmp1]) {
            PC = addr;
        }
        return 10;
    }

    int I_CALL_CC_NN() {
        int addr = fetchWord();
        memptr = addr;
        PC = (PC + 2) & 0xFFFF;

        int tmp1 = (lastOpcode >>> 3) & 7;
        if ((flags & CONDITION[tmp1]) == CONDITION_VALUES[tmp1]) {
            internalCycles((PC - 1) & 0xFFFF, 1);
            pushWord(PC);
            PC = addr;
            return 17;
        }
        return 10;
    }

    int I_LD_HL_REF_NN() {
        int addr = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        int tmp1 = readWord(addr);
        memptr = (addr + 1) & 0xFFFF;
        regs[REG_H] = (tmp1 >>> 8) & 0xFF;
        regs[REG_L] = tmp1 & 0xFF;
        return 16;
    }

    int I_LD_A_REF_NN() {
        int addr = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        memptr = (addr + 1) & 0xFFFF;
        regs[REG_A] = (dataMemory.read(addr) & 0xff);
        return 13;
    }

    int I_JP_NN() {
        PC = fetchWord();
        memptr = PC;
        return 10;
    }

    int I_CALL_NN() {
        int addr = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        internalCycles((PC - 1) & 0xFFFF, 1);
        pushWord(PC);
        PC = addr;
        memptr = PC;
        return 17;
    }

    int I_LD_B_B() {
        return 4;
    }

    int I_LD_B_C() {
        return I_LD_R_R(REG_B, REG_C);
    }

    int I_LD_B_D() {
        return I_LD_R_R(REG_B, REG_D);
    }

    int I_LD_B_E() {
        return I_LD_R_R(REG_B, REG_E);
    }

    int I_LD_B_H() {
        return I_LD_R_R(REG_B, REG_H);
    }

    int I_LD_B_L() {
        return I_LD_R_R(REG_B, REG_L);
    }

    int I_LD_B_A() {
        return I_LD_R_R(REG_B, REG_A);
    }

    int I_LD_B_REF_HL() {
        return I_LD_R_REF_HL(REG_B);
    }

    int I_LD_B_IXH() {
        regs[REG_B] = (IX >>> 8);
        return 8;
    }

    int I_LD_B_IXL() {
        regs[REG_B] = (IX & 0xFF);
        return 8;
    }

    int I_LD_B_IYH() {
        regs[REG_B] = (IY >>> 8);
        return 8;
    }

    int I_LD_B_IYL() {
        regs[REG_B] = (IY & 0xFF);
        return 8;
    }

    int I_LD_B_REF_IX_D() {
        return I_LD_R_REF_XY_D(REG_B, IX);
    }

    int I_LD_B_REF_IY_D() {
        return I_LD_R_REF_XY_D(REG_B, IY);
    }

    int I_LD_C_B() {
        return I_LD_R_R(REG_C, REG_B);
    }

    int I_LD_C_C() {
        return 4;
    }

    int I_LD_C_D() {
        return I_LD_R_R(REG_C, REG_D);
    }

    int I_LD_C_E() {
        return I_LD_R_R(REG_C, REG_E);
    }

    int I_LD_C_H() {
        return I_LD_R_R(REG_C, REG_H);
    }

    int I_LD_C_L() {
        return I_LD_R_R(REG_C, REG_L);
    }

    int I_LD_C_A() {
        return I_LD_R_R(REG_C, REG_A);
    }

    int I_LD_C_REF_HL() {
        return I_LD_R_REF_HL(REG_C);
    }

    int I_LD_C_IXH() {
        regs[REG_C] = (IX >>> 8);
        return 8;
    }

    int I_LD_C_IXL() {
        regs[REG_C] = (IX & 0xFF);
        return 8;
    }

    int I_LD_C_IYH() {
        regs[REG_C] = (IY >>> 8);
        return 8;
    }

    int I_LD_C_IYL() {
        regs[REG_C] = (IY & 0xFF);
        return 8;
    }

    int I_LD_C_REF_IX_D() {
        return I_LD_R_REF_XY_D(REG_C, IX);
    }

    int I_LD_C_REF_IY_D() {
        return I_LD_R_REF_XY_D(REG_C, IY);
    }

    int I_LD_D_B() {
        return I_LD_R_R(REG_D, REG_B);
    }

    int I_LD_D_C() {
        return I_LD_R_R(REG_D, REG_C);
    }

    int I_LD_D_D() {
        return 4;
    }

    int I_LD_D_E() {
        return I_LD_R_R(REG_D, REG_E);
    }

    int I_LD_D_H() {
        return I_LD_R_R(REG_D, REG_H);
    }

    int I_LD_D_L() {
        return I_LD_R_R(REG_D, REG_L);
    }

    int I_LD_D_A() {
        return I_LD_R_R(REG_D, REG_A);
    }

    int I_LD_D_REF_HL() {
        return I_LD_R_REF_HL(REG_D);
    }

    int I_LD_D_IXH() {
        regs[REG_D] = (IX >>> 8);
        return 8;
    }

    int I_LD_D_IXL() {
        regs[REG_D] = (IX & 0xFF);
        return 8;
    }

    int I_LD_D_IYH() {
        regs[REG_D] = (IY >>> 8);
        return 8;
    }

    int I_LD_D_IYL() {
        regs[REG_D] = (IY & 0xFF);
        return 8;
    }

    int I_LD_D_REF_IX_D() {
        return I_LD_R_REF_XY_D(REG_D, IX);
    }

    int I_LD_D_REF_IY_D() {
        return I_LD_R_REF_XY_D(REG_D, IY);
    }

    int I_LD_E_B() {
        return I_LD_R_R(REG_E, REG_B);
    }

    int I_LD_E_C() {
        return I_LD_R_R(REG_E, REG_C);
    }

    int I_LD_E_D() {
        return I_LD_R_R(REG_E, REG_D);
    }

    int I_LD_E_E() {
        return 4;
    }

    int I_LD_E_H() {
        return I_LD_R_R(REG_E, REG_H);
    }

    int I_LD_E_L() {
        return I_LD_R_R(REG_E, REG_L);
    }

    int I_LD_E_A() {
        return I_LD_R_R(REG_E, REG_A);
    }

    int I_LD_E_REF_HL() {
        return I_LD_R_REF_HL(REG_E);
    }

    int I_LD_E_IXH() {
        regs[REG_E] = (IX >>> 8);
        return 8;
    }

    int I_LD_E_IXL() {
        regs[REG_E] = (IX & 0xFF);
        return 8;
    }

    int I_LD_E_IYH() {
        regs[REG_E] = (IY >>> 8);
        return 8;
    }

    int I_LD_E_IYL() {
        regs[REG_E] = (IY & 0xFF);
        return 8;
    }

    int I_LD_E_REF_IX_D() {
        return I_LD_R_REF_XY_D(REG_E, IX);
    }

    int I_LD_E_REF_IY_D() {
        return I_LD_R_REF_XY_D(REG_E, IY);
    }

    int I_LD_H_B() {
        return I_LD_R_R(REG_H, REG_B);
    }

    int I_LD_H_C() {
        return I_LD_R_R(REG_H, REG_C);
    }

    int I_LD_H_D() {
        return I_LD_R_R(REG_H, REG_D);
    }

    int I_LD_H_E() {
        return I_LD_R_R(REG_H, REG_E);
    }

    int I_LD_H_H() {
        return 4;
    }

    int I_LD_H_L() {
        return I_LD_R_R(REG_H, REG_L);
    }

    int I_LD_H_A() {
        return I_LD_R_R(REG_H, REG_A);
    }

    int I_LD_H_REF_HL() {
        return I_LD_R_REF_HL(REG_H);
    }

    int I_LD_IXH_B() {
        IX = ((regs[REG_B] << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IXH_C() {
        IX = ((regs[REG_C] << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IXH_D() {
        IX = ((regs[REG_D] << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IXH_E() {
        IX = ((regs[REG_E] << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IXH_IXH() {
        return 8;
    }

    int I_LD_IXH_IXL() {
        IX = (IX & 0xFF) | ((IX << 8) & 0xFF00);
        return 8;
    }

    int I_LD_IXH_A() {
        IX = ((regs[REG_A] << 8) | (IX & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_B() {
        IY = ((regs[REG_B] << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_C() {
        IY = ((regs[REG_C] << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_D() {
        IY = ((regs[REG_D] << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_E() {
        IY = ((regs[REG_E] << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_A() {
        IY = ((regs[REG_A] << 8) | (IY & 0xFF)) & 0xFFFF;
        return 8;
    }

    int I_LD_IYH_IYH() {
        return 8;
    }

    int I_LD_IYH_IYL() {
        IY = (IY & 0xFF) | ((IY << 8) & 0xFF00);
        return 8;
    }

    int I_LD_H_REF_IX_D() {
        int address = indexedAddress(IX);
        regs[REG_H] = (dataMemory.read(address) & 0xFF);
        return 19;
    }

    int I_LD_H_REF_IY_D() {
        int address = indexedAddress(IY);
        regs[REG_H] = (dataMemory.read(address) & 0xFF);
        return 19;
    }

    int I_LD_L_B() {
        return I_LD_R_R(REG_L, REG_B);
    }

    int I_LD_L_C() {
        return I_LD_R_R(REG_L, REG_C);
    }

    int I_LD_L_D() {
        return I_LD_R_R(REG_L, REG_D);
    }

    int I_LD_L_E() {
        return I_LD_R_R(REG_L, REG_E);
    }

    int I_LD_L_H() {
        return I_LD_R_R(REG_L, REG_H);
    }

    int I_LD_L_L() {
        return 4;
    }

    int I_LD_L_A() {
        return I_LD_R_R(REG_L, REG_A);
    }

    int I_LD_L_REF_HL() {
        return I_LD_R_REF_HL(REG_L);
    }

    int I_LD_IXL_B() {
        IX = regs[REG_B] | (IX & 0xFF00);
        return 8;
    }

    int I_LD_IXL_C() {
        IX = regs[REG_C] | (IX & 0xFF00);
        return 8;
    }

    int I_LD_IXL_D() {
        IX = regs[REG_D] | (IX & 0xFF00);
        return 8;
    }

    int I_LD_IXL_E() {
        IX = regs[REG_E] | (IX & 0xFF00);
        return 8;
    }

    int I_LD_IXL_IXH() {
        IX = (IX & 0xFF00) | (IX >>> 8);
        return 8;
    }

    int I_LD_IXL_IXL() {
        return 8;
    }

    int I_LD_L_REF_IX_D() {
        int address = indexedAddress(IX);
        regs[REG_L] = (dataMemory.read(address) & 0xFF);
        return 19;
    }

    int I_LD_IXL_A() {
        IX = regs[REG_A] | (IX & 0xFF00);
        return 8;
    }

    int I_LD_IYL_B() {
        IY = regs[REG_B] | (IY & 0xFF00);
        return 8;
    }

    int I_LD_IYL_C() {
        IY = regs[REG_C] | (IY & 0xFF00);
        return 8;
    }

    int I_LD_IYL_D() {
        IY = regs[REG_D] | (IY & 0xFF00);
        return 8;
    }

    int I_LD_IYL_E() {
        IY = regs[REG_E] | (IY & 0xFF00);
        return 8;
    }

    int I_LD_IYL_IYH() {
        IY = (IY & 0xFF00) | (IY >>> 8);
        return 8;
    }

    int I_LD_IYL_IYL() {
        return 8;
    }

    int I_LD_IYL_A() {
        IY = regs[REG_A] | (IY & 0xFF00);
        return 8;
    }

    int I_LD_L_REF_IY_D() {
        int address = indexedAddress(IY);
        regs[REG_L] = (dataMemory.read(address) & 0xFF);
        return 19;
    }

    int I_LD_A_B() {
        return I_LD_R_R(REG_A, REG_B);
    }

    int I_LD_A_C() {
        return I_LD_R_R(REG_A, REG_C);
    }

    int I_LD_A_D() {
        return I_LD_R_R(REG_A, REG_D);
    }

    int I_LD_A_E() {
        return I_LD_R_R(REG_A, REG_E);
    }

    int I_LD_A_H() {
        return I_LD_R_R(REG_A, REG_H);
    }

    int I_LD_A_L() {
        return I_LD_R_R(REG_A, REG_L);
    }

    int I_LD_A_A() {
        return 4;
    }

    int I_LD_A_REF_HL() {
        return I_LD_R_REF_HL(REG_A);
    }

    int I_LD_A_IXH() {
        regs[REG_A] = (IX >>> 8);
        return 8;
    }

    int I_LD_A_IXL() {
        regs[REG_A] = (IX & 0xFF);
        return 8;
    }

    int I_LD_A_IYH() {
        regs[REG_A] = (IY >>> 8);
        return 8;
    }

    int I_LD_A_IYL() {
        regs[REG_A] = (IY & 0xFF);
        return 8;
    }

    int I_LD_A_REF_IX_D() {
        return I_LD_R_REF_XY_D(REG_A, IX);
    }

    int I_LD_A_REF_IY_D() {
        return I_LD_R_REF_XY_D(REG_A, IY);
    }

    int I_LD_REF_HL_B() {
        return I_LD_REF_HL_R(REG_B);
    }

    int I_LD_REF_HL_C() {
        return I_LD_REF_HL_R(REG_C);
    }

    int I_LD_REF_HL_D() {
        return I_LD_REF_HL_R(REG_D);
    }

    int I_LD_REF_HL_E() {
        return I_LD_REF_HL_R(REG_E);
    }

    int I_LD_REF_HL_H() {
        return I_LD_REF_HL_R(REG_H);
    }

    int I_LD_REF_HL_L() {
        return I_LD_REF_HL_R(REG_L);
    }

    int I_LD_REF_HL_A() {
        return I_LD_REF_HL_R(REG_A);
    }

    int I_LD_R_R(int dstReg, int srcReg) {
        regs[dstReg] = regs[srcReg];
        return 4;
    }

    int I_LD_R_REF_HL(int dstReg) {
        regs[dstReg] = dataMemory.read((regs[REG_H] << 8) | regs[REG_L]) & 0xFF;
        return 7;
    }

    int I_LD_REF_HL_R(int srcReg) {
        memory.write((regs[REG_H] << 8) | regs[REG_L], (byte) regs[srcReg]);
        return 7;
    }

    int I_LD_R_REF_XY_D(int reg, int xy) {
        int address = indexedAddress(xy);
        regs[reg] = dataMemory.read(address) & 0xFF;
        return 19;
    }

    int I_LD_REF_IX_D_B() {
        return I_LD_REF_XY_D_R(regs[REG_B], IX);
    }

    int I_LD_REF_IX_D_C() {
        return I_LD_REF_XY_D_R(regs[REG_C], IX);
    }

    int I_LD_REF_IX_D_D() {
        return I_LD_REF_XY_D_R(regs[REG_D], IX);
    }

    int I_LD_REF_IX_D_E() {
        return I_LD_REF_XY_D_R(regs[REG_E], IX);
    }

    int I_LD_REF_IX_D_H() {
        return I_LD_REF_XY_D_R(regs[REG_H], IX);
    }

    int I_LD_REF_IX_D_L() {
        return I_LD_REF_XY_D_R(regs[REG_L], IX);
    }

    int I_LD_REF_IX_D_A() {
        return I_LD_REF_XY_D_R(regs[REG_A], IX);
    }

    int I_LD_REF_IY_D_B() {
        return I_LD_REF_XY_D_R(regs[REG_B], IY);
    }

    int I_LD_REF_IY_D_C() {
        return I_LD_REF_XY_D_R(regs[REG_C], IY);
    }

    int I_LD_REF_IY_D_D() {
        return I_LD_REF_XY_D_R(regs[REG_D], IY);
    }

    int I_LD_REF_IY_D_E() {
        return I_LD_REF_XY_D_R(regs[REG_E], IY);
    }

    int I_LD_REF_IY_D_H() {
        return I_LD_REF_XY_D_R(regs[REG_H], IY);
    }

    int I_LD_REF_IY_D_L() {
        return I_LD_REF_XY_D_R(regs[REG_L], IY);
    }

    int I_LD_REF_IY_D_A() {
        return I_LD_REF_XY_D_R(regs[REG_A], IY);
    }

    int I_LD_REF_XY_D_R(int value, int xy) {
        int address = indexedAddress(xy);
        memory.write(address, (byte) value);
        return 19;
    }

    int I_HALT() {
        if (IFF[0]) {
            PC = (PC - 1) & 0xFFFF; // so a debugger shows the HALT until an interrupt comes
            halted = true;
        } else {
            runState = RunState.STATE_STOPPED_NORMAL;
        }
        return 4;
    }

    int I_RLC_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;

        int flagC = ((regValue & 0x80) != 0) ? FLAG_C : 0;
        regValue = ((regValue << 1) | (regValue >>> 7)) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_RRC_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = regValue & FLAG_C;
        regValue = ((regValue >>> 1) | (regValue << 7)) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_RL_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = ((regValue & 0x80) == 0x80) ? FLAG_C : 0;
        regValue = ((regValue << 1) | (flags & FLAG_C)) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_RR_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = regValue & FLAG_C;
        regValue = ((regValue >>> 1) | (flags << 7)) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_SLA_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;

        int flagC = ((regValue & 0x80) == 0x80) ? FLAG_C : 0;
        regValue = (regValue << 1) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_SRA_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = regValue & FLAG_C;
        regValue = ((regValue >>> 1) | (regValue & 0x80)) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_SLL_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = ((regValue & 0x80) != 0) ? FLAG_C : 0;
        regValue = ((regValue << 1) | 0x01) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_SRL_R() {
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int flagC = regValue & FLAG_C;
        regValue = (regValue >>> 1) & 0xFF;
        putreg(reg, regValue);
        flags = TABLE_SZ[regValue] | PARITY_TABLE[regValue] | flagC | TABLE_XY[regValue];
        Q = flags;

        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_BIT_N_R() {
        int bit = (lastOpcode >>> 3) & 7;
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        int result = (1 << bit) & regValue;

        flags = ((result != 0) ? (result & FLAG_S) : (FLAG_Z | FLAG_PV))
                | TABLE_XY[regValue]
                | FLAG_H
                | (flags & FLAG_C);

        if (reg == 6) {
            flags &= (~FLAG_X);
            flags &= (~FLAG_Y);
            flags |= ((memptr >>> 8) & FLAG_XY);
            Q = flags;
            return 12;
        } else {
            Q = flags;
            return 8;
        }
    }

    int I_RES_N_R() {
        int bit = (lastOpcode >>> 3) & 7;
        int reg = lastOpcode & 7;
        int regValue = getreg(reg) & 0xFF;
        regValue = (regValue & (~(1 << bit)));
        putreg(reg, regValue);
        if (reg == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_SET_N_R() {
        int tmp = (lastOpcode >>> 3) & 7;
        int tmp2 = lastOpcode & 7;
        int tmp1 = getreg(tmp2) & 0xFF;
        tmp1 = (tmp1 | (1 << tmp));
        putreg(tmp2, tmp1);
        if (tmp2 == 6) {
            return 15;
        } else {
            return 8;
        }
    }

    int I_LD_IX_NN() {
        IX = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        return 14;
    }

    int I_LD_IY_NN() {
        IY = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        return 14;
    }

    int I_LD_IX_REF_NN() {
        IX = I_LD_II_REF_NN();
        return 20;
    }

    int I_LD_IY_REF_NN() {
        IY = I_LD_II_REF_NN();
        return 20;
    }

    int I_LD_II_REF_NN() {
        int tmp = fetchWord();
        PC = (PC + 2) & 0xFFFF;
        memptr = (tmp + 1) & 0xFFFF;
        return readWord(tmp);
    }

    int I_INC_REF_IX_N() {
        return I_INC_REF_II_N(IX);
    }

    int I_INC_REF_IY_N() {
        return I_INC_REF_II_N(IY);
    }

    int I_INC_REF_II_N(int special) {
        int address = indexedAddress(special);
        int value = dataMemory.read(address) & 0xFF;
        internalCycles(address, 1);

        int sum = (value + 1) & 0x1FF;
        int sumByte = sum & 0xFF;
        flags = TABLE_SZ[sumByte] | (TABLE_HP[sum ^ 1 ^ value]) | (flags & FLAG_C) | TABLE_XY[sumByte];

        memory.write(address, (byte) sumByte);
        Q = flags;
        return 23;
    }

    int I_EX_REF_SP_IX() {
        IX = swapStackTop(IX);
        return 23;
    }

    int I_EX_REF_SP_IY() {
        IY = swapStackTop(IY);
        return 23;
    }

    int I_JP_REF_IX() {
        PC = IX;
        return 8;
    }

    int I_JP_REF_IY() {
        PC = IY;
        return 8;
    }

    int I_LD_SP_IX() {
        internalRefreshCycles(2);
        SP = IX;
        return 10;
    }

    int I_LD_SP_IY() {
        internalRefreshCycles(2);
        SP = IY;
        return 10;
    }

    int I_RLC_REF_IX_N_R(byte operand) {
        return I_RLC_REF_II_N_R(operand, IX);
    }

    int I_RLC_REF_IY_N_R(byte operand) {
        return I_RLC_REF_II_N_R(operand, IY);
    }

    int I_RLC_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = ((addrValue & 0x80) != 0) ? FLAG_C : 0;
        int res = ((addrValue << 1) | (addrValue >>> 7)) & 0xFF;
        memory.write(addr, (byte) res);
        flags = TABLE_SZ[res] | PARITY_TABLE[res] | c | TABLE_XY[res];

        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_RRC_REF_IX_N_R(byte operand) {
        return I_RRC_REF_II_N_R(operand, IX);
    }

    int I_RRC_REF_IY_N_R(byte operand) {
        return I_RRC_REF_II_N_R(operand, IY);
    }

    int I_RRC_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xffff;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = addrValue & 1;
        int res = (((addrValue >>> 1) & 0x7F) | (c << 7)) & 0xFF;
        memory.write(addr, (byte) (res & 0xFF));
        flags = TABLE_SZ[res] | EmulatorTables.PARITY_TABLE[res] | c | TABLE_XY[res];

        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_RL_REF_IX_N_R(byte operand) {
        return I_RL_REF_II_N_R(operand, IX);
    }

    int I_RL_REF_IY_N_R(byte operand) {
        return I_RL_REF_II_N_R(operand, IY);
    }

    int I_RL_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xffff;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = (addrValue >>> 7) & 1;
        int res = ((((addrValue << 1) & 0xFF) | flags & FLAG_C) & 0xFF);
        memory.write(addr, (byte) (res & 0xFF));

        flags = TABLE_SZ[res] | EmulatorTables.PARITY_TABLE[res] | c | TABLE_XY[res];
        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_RR_REF_IX_N_R(byte operand) {
        return I_RR_REF_II_N_R(operand, IX);
    }

    int I_RR_REF_IY_N_R(byte operand) {
        return I_RR_REF_II_N_R(operand, IY);
    }

    int I_RR_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = addrValue & 1;
        int res = ((((addrValue >> 1) & 0xFF) | (flags & FLAG_C) << 7) & 0xFF);
        memory.write(addr, (byte) (res & 0xFF));

        flags = TABLE_SZ[res] | EmulatorTables.PARITY_TABLE[res] | c | TABLE_XY[res];
        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_SLA_REF_IX_N_R(byte operand) {
        return I_SLA_REF_II_N_R(operand, IX);
    }

    int I_SLA_REF_IY_N_R(byte operand) {
        return I_SLA_REF_II_N_R(operand, IY);
    }

    int I_SLA_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = (addrValue >>> 7) & 1;
        int res = (addrValue << 1) & 0xFE;
        memory.write(addr, (byte) res);
        flags = TABLE_SZ[res] | EmulatorTables.PARITY_TABLE[res] | c | TABLE_XY[res];

        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_SRA_REF_IX_N_R(byte operand) {
        return I_SRA_REF_II_N_R(operand, IX);
    }

    int I_SRA_REF_IY_N_R(byte operand) {
        return I_SRA_REF_II_N_R(operand, IY);
    }

    int I_SRA_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = addrValue & 1;
        int res = (addrValue >> 1) & 0xFF | (addrValue & 0x80);
        memory.write(addr, (byte) res);

        flags = TABLE_SZ[res] | EmulatorTables.PARITY_TABLE[res] | c | TABLE_XY[res];
        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        Q = flags;
        return 23;
    }

    int I_SLL_REF_IX_N_R(byte operand) {
        return I_SLL_REF_II_N_R(operand, IX);
    }

    int I_SLL_REF_IY_N_R(byte operand) {
        return I_SLL_REF_II_N_R(operand, IY);
    }

    int I_SLL_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = ((addrValue & 0x80) != 0) ? FLAG_C : 0;
        int res = ((addrValue << 1) | 0x01) & 0xFF;

        memory.write(addr, (byte) res);
        flags = TABLE_SZ[res] | PARITY_TABLE[res] | c | TABLE_XY[res];

        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res;
        Q = flags;
        return 23;
    }

    int I_SRL_REF_IX_N_R(byte operand) {
        return I_SRL_REF_II_N_R(operand, IX);
    }

    int I_SRL_REF_IY_N_R(byte operand) {
        return I_SRL_REF_II_N_R(operand, IY);
    }

    int I_SRL_REF_II_N_R(byte operand, int special) {
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int c = ((addrValue & 0x01) != 0) ? FLAG_C : 0;
        int res = (addrValue >>> 1) & 0xFF;
        memory.write(addr, (byte) res);

        flags = TABLE_SZ[res] | PARITY_TABLE[res] | c | TABLE_XY[res];
        // regs[6] is unused, so it's ok to set it
        regs[lastOpcode & 7] = res;
        Q = flags;
        return 23;
    }

    int I_BIT_N_REF_IX_N(byte operand) {
        return I_BIT_N_REF_II_N(operand, IX);
    }

    int I_BIT_N_REF_IY_N(byte operand) {
        return I_BIT_N_REF_II_N(operand, IY);
    }

    int I_BIT_N_REF_II_N(byte operand, int special) {
        int bit = (lastOpcode >>> 3) & 7;
        int address = (special + operand) & 0xFFFF;
        memptr = address;
        byte addrValue = dataMemory.read(address);
        internalCycles(address, 1);
        int result = (1 << bit) & addrValue;

        flags = ((flags & FLAG_C)
                | FLAG_H
                | ((result == 0) ? (FLAG_Z | FLAG_PV) : 0))
                | TABLE_XY[address >>> 8];
        if (bit == 7) {
            flags |= ((result == 0x80) ? FLAG_S : 0);
        }
        Q = flags;
        return 20;
    }

    int I_RES_N_REF_IX_N_R(byte operand) {
        return I_RES_N_REF_II_N_R(operand, IX);
    }

    int I_RES_N_REF_IY_N_R(byte operand) {
        return I_RES_N_REF_II_N_R(operand, IY);
    }

    int I_RES_N_REF_II_N_R(byte operand, int special) {
        int bitNumber = (lastOpcode >>> 3) & 7;
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);
        int res = (addrValue & (~(1 << bitNumber)));
        memory.write(addr, (byte) (res & 0xff));
        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res & 0xFF;
        return 23;
    }

    int I_SET_N_REF_IX_N_R(byte operand) {
        return I_SET_N_REF_II_N_R(operand, IX);
    }

    int I_SET_N_REF_IY_N_R(byte operand) {
        return I_SET_N_REF_II_N_R(operand, IY);
    }

    int I_SET_N_REF_II_N_R(byte operand, int special) {
        int bitNumber = (lastOpcode >>> 3) & 7;
        int addr = (special + operand) & 0xFFFF;
        memptr = addr;
        int addrValue = dataMemory.read(addr) & 0xFF;
        internalCycles(addr, 1);

        int res = (addrValue | (1 << bitNumber)) & 0xFF;
        memory.write(addr, (byte) res);

        // regs[6] is unused, so it's ok
        regs[lastOpcode & 7] = res;
        return 23;
    }

    int I_LD_IXH_N() {
        IX = (((memory.read(PC) & 0xFF) << 8) | (IX & 0xFF)) & 0xFFFF;
        PC = (PC + 1) & 0xFFFF;
        return 11;
    }

    int I_LD_IYH_N() {
        IY = (((memory.read(PC) & 0xFF) << 8) | (IY & 0xFF)) & 0xFFFF;
        PC = (PC + 1) & 0xFFFF;
        return 11;
    }

    int I_LD_IXL_N() {
        IX = ((IX & 0xFF00) | (memory.read(PC) & 0xFF)) & 0xFFFF;
        PC = (PC + 1) & 0xFFFF;
        return 11;
    }

    int I_LD_IYL_N() {
        IY = ((IY & 0xFF00) | (memory.read(PC) & 0xFF)) & 0xFFFF;
        PC = (PC + 1) & 0xFFFF;
        return 11;
    }
}
