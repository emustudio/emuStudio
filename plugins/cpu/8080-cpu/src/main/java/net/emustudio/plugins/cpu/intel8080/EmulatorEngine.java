/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.cpu.AccurateFrequencyRunner;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080.Sample;
import net.emustudio.plugins.cpu.intel8080.api.Context8080.Signal;
import net.emustudio.plugins.cpu.intel8080.gui.DecoderImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import java.util.Map;

import static net.emustudio.plugins.cpu.intel8080.DispatchTables.DISPATCH_TABLE;
import static net.emustudio.plugins.cpu.intel8080.api.Context8080.Signal.*;

public class EmulatorEngine {
    public static final int REG_A = 7, REG_B = 0, REG_C = 1, REG_D = 2, REG_E = 3, REG_H = 4, REG_L = 5;
    public static final int FLAG_S = 0x80, FLAG_Z = 0x40, FLAG_AC = 0x10, FLAG_P = 0x4, FLAG_C = 0x1;
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulatorEngine.class);
    private final static int[] CONDITION = new int[]{
            FLAG_Z, FLAG_Z, FLAG_C, FLAG_C, FLAG_P, FLAG_P, FLAG_S, FLAG_S
    };
    private final static int[] CONDITION_VALUES = new int[]{
            0, FLAG_Z, 0, FLAG_C, 0, FLAG_P, 0, FLAG_S
    };
    private final static Map<Integer, Integer> RST_MAP = Map.of(
            0xC7, 0,
            0xCF, 0x8,
            0xD7, 0x10,
            0xDF, 0x18,
            0xE7, 0x20,
            0xEF, 0x28,
            0xF7, 0x30,
            0xFF, 0x38
    );
    public final DebuggingSupport debugger;
    private final Context8080Impl context;
    private final AccurateFrequencyRunner preciseRunner = new AccurateFrequencyRunner();
    public volatile boolean INTE = false; // enabling / disabling of interrupts
    public int PC = 0; // program counter
    public int SP = 0; // stack pointer
    public int[] regs = new int[8];
    public short flags = 2; // registers
    public volatile CPU.RunState currentRunState = CPU.RunState.STATE_STOPPED_NORMAL;
    private MemoryContext<Byte> memory;
    private boolean isINT = false;
    private short b1 = 0; // the raw interrupt instruction
    private short b2 = 0;
    private short b3 = 0;
    private int lastOpcode;
    private volatile boolean busCaptureEnabled;
    private volatile boolean writeProtected;
    // Address and data in the low 24 bits, transfer signals above them.
    private volatile long bus;

    public EmulatorEngine(MemoryContext<Byte> memory, Context8080Impl context) {
        this.debugger = new DebuggingSupport("8080", StepView.AccessFormat.BYTE,
                new DecoderImpl(DebuggingSupport.readOnly(memory, at -> at & 0xFFFF)));
        debugger.setDescription(String.join("\n",
                "Intel 8080",
                "",
                "Registers: A, B, C, D, E, H, L, F, BC, DE, HL, PC, SP, INTE.",
                "Example: mem[HL]"));
        debugger.addMemoryFunctions(memory);
        this.memory = memory;
        MemoryContext<Byte> tracedMemory = debugger.instrument(memory);
        debugger.onActivityChanged(
                active -> {
                    this.memory = active ? tracedMemory : memory;
                });
        String[] names = {"B", "C", "D", "E", "H", "L", "M", "A"};
        for (int i = 0; i < names.length; i++) {
            if (i == 6) continue;
            final int index = i;
            debugger.register(names[i], 1, () -> regs[index]);
        }
        debugger.register("INTE", 1, () -> INTE ? 1 : 0);
        debugger.register("PC", 2, () -> PC);
        debugger.register("SP", 2, () -> SP);
        debugger.register("F", 1, () -> flags & 255);
        debugger.registerPair("BC", "B", "C");
        debugger.registerPair("DE", "D", "E");
        debugger.registerPair("HL", "H", "L");
        this.context = context;
    }

    public void reset(int startPos) {
        Arrays.fill(regs, 0);
        SP = 0;
        flags = 2; //0000 0010b
        PC = normalizeAddress(startPos);
        INTE = false;
        isINT = false;
        captureBus(PC, 0, 0);
        currentRunState = CPU.RunState.STATE_STOPPED_BREAK;
    }

    public CPU.RunState step() throws Exception {
        currentRunState = CPU.RunState.STATE_STOPPED_BREAK;
        try {
            dispatch();
        } catch (Exception e) {
            throw e;
        } catch (Throwable e) {
            throw new Exception(e);
        }
        return currentRunState;
    }

    public CPU.RunState run() {
        currentRunState = CPU.RunState.STATE_RUNNING;
        return preciseRunner.run(
                () -> (double) context.getCPUFrequency(),
                () -> {
                    try {
                        int cycles = dispatch();
                        preciseRunner.addExecutedCycles(cycles);
                        context.passedCycles(cycles);
                    } catch (IndexOutOfBoundsException e) {
                        LOGGER.error("Unexpected error", e);
                        currentRunState = CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
                    } catch (Throwable e) {
                        LOGGER.error("Unexpected error", e);
                        currentRunState = CPU.RunState.STATE_STOPPED_BAD_INSTR;
                    }
                    return currentRunState;
                }
        );
    }

    private int dispatch() throws Throwable {
        if (!debugger.begin(PC)) {
            currentRunState = CPU.RunState.STATE_STOPPED_BREAK;
            return 0;
        }
        boolean completed = false;
        try {
            int cycles = dispatchRaw();
            completed = currentRunState != CPU.RunState.STATE_STOPPED_BAD_INSTR
                    && currentRunState != CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
            return cycles;
        } finally {
            if (debugger.end(completed, PC) && completed
                    && (currentRunState == CPU.RunState.STATE_RUNNING
                    || currentRunState == CPU.RunState.STATE_STOPPED_BREAK)) {
                currentRunState = CPU.RunState.STATE_STOPPED_BREAK;
            }
        }
    }

    private int dispatchRaw() throws Throwable {
        /* if the interrupt is waiting, the instruction is represented by bytes (b1,b2,b3) which represents either
         * rst or a call instruction from an external peripheral device
         */
        if (isINT) {
            isINT = false;
            if (INTE) {
                if (debugger.isActive() && (RST_MAP.containsKey(b1 & 0xFF) || b1 == 0xCD)) {
                    debugger.describeInterrupt("INT " + (b1 == 0xCD ? "CALL" : "RST"),
                            b1 == 0xCD ? String.format("%02X %02X %02X", b1 & 255, b2 & 255, b3 & 255)
                                    : String.format("%02X", b1 & 255));
                }
                Integer maybeAddress = RST_MAP.get(b1 & 0xFF);
                if (maybeAddress != null) { // RST
                    captureBus(PC, b1, INT.mask() | M1.mask());
                    SP = (SP - 2) & 0xFFFF;
                    writeStack(PC);
                    PC = maybeAddress;
                    return 11;
                } else if (b1 == 0xCD) {  // CALL
                    captureBus(PC, b1, INT.mask() | M1.mask());
                    SP = (SP - 2) & 0xFFFF;
                    writeStack((PC + 2) & 0xFFFF);
                    PC = ((b3 & 0xFF) << 8) | (b2 & 0xFF);
                    return 17;
                }
            }
        }

        try {
            lastOpcode = readByte(PC, M1.mask());
        } catch (NullPointerException e) {
            LOGGER.error("NPE; PC={}", Integer.toHexString(PC), e);
            currentRunState = CPU.RunState.STATE_STOPPED_ADDR_FALLOUT;
            return 0;
        }
        PC = (PC + 1) & 0xFFFF;

        MethodHandle instr = DISPATCH_TABLE[lastOpcode];
        if (instr != null) {
            return (int) instr.invokeExact(this);
        }
        currentRunState = CPU.RunState.STATE_STOPPED_BAD_INSTR;
        return 0;
    }

    public void interrupt(short b1, short b2, short b3) {
        if (!INTE) {
            return;
        }
        isINT = true;
        this.b1 = b1;
        this.b2 = b2;
        this.b3 = b3;
    }

    /* Get an 8080 register and return it */
    private int getreg(int reg) {
        if (reg == 6) {
            return readByte((regs[REG_H] << 8) | regs[REG_L]);
        }
        return regs[reg];
    }

    /* Put a value into an 8080 register from memory */
    private void putreg(int reg, int val) {
        if (reg == 6) {
            writeByte((regs[REG_H] << 8) | regs[REG_L], val);
        } else {
            regs[reg] = val & 0xFF;
        }
    }

    private void putpair(int reg, int val) {
        if (reg == 3) {
            SP = val & 0xFFFF;
        } else {
            int index = reg * 2;
            regs[index] = (val >>> 8) & 0xFF;
            regs[index + 1] = val & 0xFF;
        }
    }

    private int getpair(int reg) {
        if (reg == 3) {
            return SP;
        }
        int index = reg * 2;
        return regs[index] << 8 | regs[index + 1];
    }

    /* Return the value of a selected register pair, in PUSH
     format where 3 means regs[REG_A]& flags, not SP
     */
    private int getpush(int reg) {
        switch (reg) {
            case 0:
                return (regs[REG_B] << 8) | regs[REG_C];
            case 1:
                return (regs[REG_D] << 8) | regs[REG_E];
            case 2:
                return (regs[REG_H] << 8) | regs[REG_L];
            case 3:
                return (regs[REG_A] << 8) | (flags & 0xD7) | 2;
        }
        return 0;
    }

    /* Place data into the indicated register pair, in PUSH
     format where 3 means regs[REG_A]& flags, not SP
     */
    private void putpush(int reg, int val) {
        int high, low;
        high = (val >>> 8) & 0xFF;
        low = val & 0xFF;
        switch (reg) {
            case 0:
                regs[REG_B] = high;
                regs[REG_C] = low;
                break;
            case 1:
                regs[REG_D] = high;
                regs[REG_E] = low;
                break;
            case 2:
                regs[REG_H] = high;
                regs[REG_L] = low;
                break;
            case 3:
                regs[REG_A] = high;
                flags = (short) (low & 0xD7 | 2);
                break;
        }
    }

    private void auxCarry(int before, int sumWith) {
        int mask = sumWith & before;
        int xormask = sumWith ^ before;

        int C0 = mask & 1;
        int C1 = ((mask >>> 1) ^ (C0 & (xormask >>> 1))) & 1;
        int C2 = ((mask >>> 2) ^ (C1 & (xormask >>> 2))) & 1;
        int C3 = ((mask >>> 3) ^ (C2 & (xormask >>> 3))) & 1;

        if (C3 != 0) {
            flags |= FLAG_AC;
        } else {
            flags &= (~FLAG_AC);
        }
    }

    private int readByte(int address) {
        return readByte(address, 0);
    }

    private int readByte(int address, int signals) {
        int data = memory.read(address) & 0xFF;
        captureBus(address, data, MEMR.mask() | signals);
        return data;
    }

    private int readWord(int address) {
        return readWord(address, 0);
    }

    private int readWord(int address, int signals) {
        Byte[] read = memory.read(address, 2);
        int readSignals = MEMR.mask() | signals;
        captureBus(address, read[0], readSignals);
        captureBus(address + 1, read[1], readSignals);
        return ((read[1] << 8) | (read[0] & 0xFF)) & 0xFFFF;
    }

    private int readStack() {
        return readWord(SP, STACK.mask());
    }

    private void writeByte(int address, int value) {
        if (!writeProtected) memory.write(address, (byte) value);
        captureBus(address, value, WO.mask());
    }

    private void writeWord(int address, int value, int signals) {
        if (!writeProtected) memory.write(address, new Byte[]{(byte) value, (byte) (value >>> 8)}, 2);
        int writeSignals = WO.mask() | signals;
        captureBus(address, value, writeSignals);
        captureBus(address + 1, value >>> 8, writeSignals);
    }

    private void writeStack(int value) {
        writeWord(SP, value, STACK.mask());
    }

    void setBusCaptureEnabled(boolean enabled) {
        busCaptureEnabled = enabled;
    }

    void setWriteProtected(boolean protectedMemory) {
        writeProtected = protectedMemory;
    }

    private void captureBus(int address, int data, int signals) {
        if (busCaptureEnabled) {
            bus = ((long) signals << 24) | ((data & 0xFFL) << 16) | (address & 0xFFFFL);
        }
    }

    Sample sampleBus() {
        long transfer = bus;
        int signals = (int) (transfer >>> 24);
        if (INTE) signals |= Signal.INTE.mask();
        if (writeProtected) signals |= PROT.mask();
        return new Sample((int) transfer & 0xFFFF, (int) (transfer >>> 16) & 0xFF, signals);
    }

    void examine(int address) {
        int location = normalizeAddress(address);
        readByte(location);
        PC = location;
    }

    void deposit(int address, int data) {
        if (writeProtected) throw new IllegalStateException("Memory is protected");
        int location = normalizeAddress(address);
        writeByte(location, data);
        PC = location;
    }

    public int I_NOP() {
        return 4;
    }

    public int I_RLC() {
        int temp = (regs[REG_A] & 0x80) >>> 7;

        flags &= (~FLAG_C);
        flags |= (short) temp;

        regs[REG_A] = (regs[REG_A] << 1 | temp) & 0xFF;
        return 4;
    }

    public int I_RRC() {
        int temp = regs[REG_A] & 0x01;

        flags &= (~FLAG_C);
        flags |= (short) temp;

        regs[REG_A] = ((regs[REG_A] >>> 1) | (temp << 7)) & 0xFF;
        return 4;
    }

    public int I_RAL() {
        int temp = regs[REG_A] << 1;
        regs[REG_A] = temp & 0xFF;
        regs[REG_A] |= (flags & FLAG_C);

        flags &= (~FLAG_C);
        flags |= EmulatorTables.CARRY_TABLE[temp];
        return 4;
    }

    public int I_RAR() {
        int newCarry = regs[REG_A] & 1;
        regs[REG_A] = regs[REG_A] >>> 1;
        if ((flags & FLAG_C) == FLAG_C) {
            regs[REG_A] |= 0x80;
        }
        flags &= (~FLAG_C);
        flags |= (short) newCarry;

        return 4;
    }

    public int I_SHLD() {
        int DAR = readWord(PC);
        PC = (PC + 2) & 0xFFFF;
        writeWord(DAR, getpair(2), 0);
        return 16;
    }

    public int I_DAA() {
        int temp = regs[REG_A];

        boolean acFlag = (flags & FLAG_AC) == FLAG_AC;
        boolean cFlag = (flags & FLAG_C) == FLAG_C;

        if (acFlag || (temp & 0x0F) > 9) {
            temp += 6;
            auxCarry(regs[REG_A], 6);
            if ((temp & 0x100) == 0x100) {
                flags |= FLAG_C;
            } else {
                flags &= ~FLAG_C;
            }
        }
        if (cFlag || ((temp >>> 4) & 0x0F) > 9) {
            temp += 0x60;
            if ((temp & 0x100) == 0x100) {
                flags |= FLAG_C;
            } else {
                flags &= ~FLAG_C;
            }
        }
        regs[REG_A] = temp & 0xFF;
        flags = (short) (EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]] | (flags & FLAG_C) | (flags & FLAG_AC));
        return 4;
    }

    public int I_LHLD() {
        int DAR = readWord(PC);
        PC = (PC + 2) & 0xFFFF;
        regs[REG_L] = readByte(DAR);
        regs[REG_H] = readByte(DAR + 1);
        return 16;
    }

    public int I_CMA() {
        regs[REG_A] = ~regs[REG_A];
        regs[REG_A] &= 0xFF;
        return 4;
    }

    public int I_STA() {
        int DAR = readWord(PC);
        PC = (PC + 2) & 0xFFFF;
        writeByte(DAR, regs[REG_A]);
        return 13;
    }

    public int I_STC() {
        flags |= FLAG_C;
        return 4;
    }

    public int I_LDA() {
        int DAR = readWord(PC);
        PC = (PC + 2) & 0xFFFF;
        regs[REG_A] = readByte(DAR);
        return 13;
    }

    public int I_CMC() {
        if ((flags & FLAG_C) != 0) {
            flags &= (~FLAG_C);
        } else {
            flags |= FLAG_C;
        }
        return 4;
    }

    public int I_HLT() {
        currentRunState = CPU.RunState.STATE_STOPPED_NORMAL;
        captureBus(PC - 1, lastOpcode, MEMR.mask() | M1.mask() | HLTA.mask());
        return 7;
    }

    public int I_JMP() {
        PC = readWord(PC);
        return 10;
    }

    public int I_ADI() {
        int DAR = regs[REG_A];
        int diff = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] += diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(DAR, diff);

        regs[REG_A] &= 0xFF;
        return 7;
    }

    public int I_RET() {
        PC = readStack();
        SP = (SP + 2) & 0xFFFF;
        return 10;
    }

    public int I_CALL() {
        SP = (SP - 2) & 0xFFFF;
        writeStack((PC + 2) & 0xFFFF);
        PC = readWord(PC);
        return 17;
    }

    public int I_ACI() {
        int X = regs[REG_A];
        int diff = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        if ((flags & FLAG_C) == FLAG_C) {
            diff++;
        }
        regs[REG_A] += diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(X, diff);

        regs[REG_A] &= 0xFF;
        return 7;
    }

    public int I_OUT() {
        int DAR = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        context.writeIO(DAR, (byte) regs[REG_A]);
        captureBus((DAR << 8) | DAR, regs[REG_A], OUT.mask() | WO.mask());
        return 10;
    }

    public int I_SUI() {
        int DAR = regs[REG_A];
        int diff = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(DAR, (-diff) & 0xFF);

        regs[REG_A] &= 0xFF;
        return 7;
    }

    public int I_IN() {
        int DAR = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        regs[REG_A] = context.readIO(DAR) & 0xFF;
        captureBus((DAR << 8) | DAR, regs[REG_A], INP.mask());
        return 10;
    }

    public int I_SBI() {
        int DAR = regs[REG_A];
        int diff = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        if ((flags & FLAG_C) != 0) {
            diff++;
        }
        regs[REG_A] -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(DAR, (-diff) & 0xFF);

        regs[REG_A] &= 0xFF;
        return 7;
    }

    public int I_XTHL() {
        int DAR = readStack();
        writeStack((regs[REG_H] << 8) | regs[REG_L]);
        regs[REG_H] = (DAR >>> 8) & 0xFF;
        regs[REG_L] = DAR & 0xFF;
        return 18;
    }

    public int I_ANI() {
        regs[REG_A] &= readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 7;
    }

    public int I_PCHL() {
        PC = (regs[REG_H] << 8) | regs[REG_L];
        return 5;
    }

    public int I_XCHG() {
        int x = regs[REG_H];
        int y = regs[REG_L];
        regs[REG_H] = regs[REG_D];
        regs[REG_L] = regs[REG_E];
        regs[REG_D] = x;
        regs[REG_E] = y;
        return 4;
    }

    public int I_XRI() {
        regs[REG_A] ^= readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 7;
    }

    public int I_DI() {
        INTE = false;
        return 4;
    }

    public int I_ORI() {
        regs[REG_A] |= readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 7;
    }

    public int I_SPHL() {
        SP = ((regs[REG_H] << 8) | regs[REG_L]) & 0xFFFF;
        return 5;
    }

    public int I_EI() {
        INTE = true;
        return 4;
    }

    public int I_CPI() {
        int X = regs[REG_A];
        int DAR = regs[REG_A] & 0xFF;
        int diff = readByte(PC);
        PC = (PC + 1) & 0xFFFF;
        DAR -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[DAR & 0x1FF];
        auxCarry(X, (-diff) & 0xFF);

        return 7;
    }

    public int I_MOV() {
        putreg((lastOpcode >>> 3) & 0x07, getreg(lastOpcode & 0x07));
        if (((lastOpcode & 0x07) == 6) || (((lastOpcode >>> 3) & 0x07) == 6)) {
            return 7;
        } else {
            return 5;
        }
    }

    public int I_MVI() {
        putreg((lastOpcode >>> 3) & 0x07, readByte(PC));
        PC = (PC + 1) & 0xFFFF;
        if (((lastOpcode >>> 3) & 0x07) == 6) {
            return 10;
        } else {
            return 7;
        }
    }

    public int I_LXI() {
        putpair((lastOpcode >>> 4) & 0x03, readWord(PC));
        PC = (PC + 2) & 0xFFFF;
        return 10;
    }

    public int I_LDAX() {
        int address = getpair((lastOpcode >>> 4) & 0x03);
        putreg(7, readByte(address));
        return 7;
    }

    public int I_STAX() {
        writeByte(getpair((lastOpcode >>> 4) & 0x03), getreg(7));
        return 7;
    }

    public int I_CMP() {
        int X = regs[REG_A];
        int DAR = X & 0xFF;
        int diff = getreg(lastOpcode & 0x07);
        DAR -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[DAR & 0x1FF];
        auxCarry(X, (-diff) & 0xFF);

        return ((lastOpcode & 0x07) == 6) ? 7 : 4;
    }

    public int I_JMP_COND() {
        int index = (lastOpcode >>> 3) & 0x07;
        if ((flags & CONDITION[index]) == CONDITION_VALUES[index]) {
            PC = readWord(PC);
        } else {
            PC = (PC + 2) & 0xFFFF;
        }
        return 10;
    }

    public int I_CALL_COND() {
        int index = (lastOpcode >>> 3) & 0x07;
        if ((flags & CONDITION[index]) == CONDITION_VALUES[index]) {
            int DAR = readWord(PC);
            SP = (SP - 2) & 0xFFFF;
            writeStack((PC + 2) & 0xFFFF);
            PC = DAR;
            return 17;
        } else {
            PC = (PC + 2) & 0xFFFF;
            return 11;
        }
    }

    public int I_RET_COND() {
        int index = (lastOpcode >>> 3) & 0x07;
        if ((flags & CONDITION[index]) == CONDITION_VALUES[index]) {
            PC = readStack();
            SP = (SP + 2) & 0xFFFF;
        }
        return 10;
    }

    public int I_RST() {
        SP = (SP - 2) & 0xFFFF;
        writeStack(PC);
        PC = lastOpcode & 0x38;
        return 11;
    }

    public int I_PUSH() {
        int DAR = getpush((lastOpcode >>> 4) & 0x03);
        SP = (SP - 2) & 0xFFFF;
        writeStack(DAR);
        return 11;
    }

    public int I_POP() {
        int DAR = readStack();
        SP = (SP + 2) & 0xFFFF;
        putpush((lastOpcode >>> 4) & 0x03, DAR);
        return 10;
    }

    public int I_ADD() {
        int X = regs[REG_A];
        int diff = getreg(lastOpcode & 0x07);
        regs[REG_A] += diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(X, diff);

        regs[REG_A] &= 0xFF;
        return ((lastOpcode & 0x07) == 6) ? 7 : 4;
    }

    public int I_ADC() {
        int X = regs[REG_A];
        int diff = getreg(lastOpcode & 0x07);
        if ((flags & FLAG_C) == FLAG_C) {
            diff++;
        }
        regs[REG_A] += diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(X, diff);

        regs[REG_A] &= 0xFF;
        return ((lastOpcode & 0x07) == 6) ? 7 : 4;
    }

    public int I_SUB() {
        int X = regs[REG_A];
        int diff = getreg(lastOpcode & 0x07);
        regs[REG_A] -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(X, (-diff) & 0xFF);

        regs[REG_A] &= 0xFF;
        return ((lastOpcode & 0x07) == 6) ? 7 : 4;
    }

    public int I_SBB() {
        int X = regs[REG_A];
        int diff = getreg(lastOpcode & 0x07);
        if ((flags & FLAG_C) != 0) {
            diff++;
        }
        regs[REG_A] -= diff;

        flags = EmulatorTables.SIGN_ZERO_PARITY_CARRY_TABLE[regs[REG_A] & 0x1FF];
        auxCarry(X, (-diff) & 0xFF);

        regs[REG_A] &= 0xFF;
        return ((lastOpcode & 0x07) == 6) ? 7 : 4;
    }

    public int I_INR() {
        int DAR = (getreg((lastOpcode >>> 3) & 0x07) + 1) & 0xFF;
        flags = (short) (EmulatorTables.INC_TABLE[DAR] | (flags & FLAG_C));
        putreg((lastOpcode >>> 3) & 0x07, DAR);
        return 5;
    }

    public int I_DCR() {
        int DAR = (getreg((lastOpcode >>> 3) & 0x07) - 1) & 0xFF;
        flags = (short) (EmulatorTables.DEC_TABLE[DAR] | (flags & FLAG_C));
        putreg((lastOpcode >>> 3) & 0x07, DAR);
        return 5;
    }

    public int I_INX() {
        int DAR = (getpair((lastOpcode >>> 4) & 0x03) + 1) & 0xFFFF;
        putpair((lastOpcode >>> 4) & 0x03, DAR);
        return 5;
    }

    public int I_DCX() {
        int DAR = (getpair((lastOpcode >>> 4) & 0x03) - 1) & 0xFFFF;
        putpair((lastOpcode >>> 4) & 0x03, DAR);
        return 5;
    }

    public int I_DAD() {
        int DAR = getpair((lastOpcode >>> 4) & 0x03);
        DAR += getpair(2);
        if ((DAR & 0x10000) != 0) {
            flags |= FLAG_C;
        } else {
            flags &= (~FLAG_C);
        }
        DAR = DAR & 0xFFFF;
        putpair(2, DAR);
        return 10;
    }

    public int I_ANA() {
        regs[REG_A] &= getreg(lastOpcode & 0x07);
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 4;
    }

    public int I_XRA() {
        regs[REG_A] ^= getreg(lastOpcode & 0x07);
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 4;
    }

    public int I_ORA() {
        regs[REG_A] |= getreg(lastOpcode & 0x07);
        flags = EmulatorTables.SIGN_ZERO_PARITY_TABLE[regs[REG_A]];
        return 4;
    }

    private int normalizeAddress(int address) {
        return (address < 0) ? 0 : (address & 0xFFFF);
    }
}
