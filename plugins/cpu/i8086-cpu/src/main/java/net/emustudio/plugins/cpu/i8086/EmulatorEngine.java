/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntUnaryOperator;
import java.util.function.IntSupplier;

import static net.emustudio.plugins.cpu.i8086.EmulatorTables.*;

final class EmulatorEngine {
    static final int ADDRESS_MASK = 0xfffff;
    static final int RESET_VECTOR = 0xffff0;

    private static final int AX = 0, CX = 1, DX = 2, BX = 3, SP = 4, BP = 5, SI = 6, DI = 7;
    private static final int ES = 0, CS = 1, SS = 2, DS = 3;
    private static final int CF = 1, PF = 4, AF = 0x10, ZF = 0x40, SF = 0x80;
    private static final int TF = 0x100, IF = 0x200, DF = 0x400, OF = 0x800;
    private static final int FLAGS_MASK = 0x0fd5, FLAGS_FIXED = 0xf002;
    private static final int INTERRUPT_SHADOW = 1, STACK_SEGMENT_SHADOW = 2;

    final int[] general = new int[8];
    final int[] segments = new int[4];
    final Instruction instruction = new Instruction();
    int ip, flags;
    boolean halted;

    private final boolean narrowBus;
    private final MemoryContext<Byte> memory;
    private final Context8086.Bus bus;
    private final PrefetchQueue prefetch;
    private final AtomicBoolean pendingNonMaskableInterrupt = new AtomicBoolean();
    private final IntUnaryOperator fetchByte = this::fetch;
    private int cycles, executionClocks, addressingClocks, extraClocks, shadow, effectiveOffset, effectiveSegment;
    private int repeatExit, firstInstructionByte, lastInstructionByte, modRmFetchClock, wideReadPrefetchMargin, opcodeTiming;
    private boolean interrupted, trapPending, redirected, repeating, busLocked, stalledOnOperandFetch, readingOpcode;
    private boolean lastByteStalled, modRmFetchStalled, delayedDirectBranch, wideDisplacementAtFetchEnd, loopOpcodeStalled;
    CpuDebugging debugger;

    EmulatorEngine(boolean narrowBus, MemoryContext<Byte> memory, Context8086.Bus bus) {
        this.narrowBus = narrowBus;
        this.memory = memory;
        this.bus = bus;
        prefetch = new PrefetchQueue(narrowBus, memory, this::advanceCycles, bus::isReady, this::grantBusCycle);
    }

    void reset() {
        Arrays.fill(general, 0);
        Arrays.fill(segments, 0);
        segments[CS] = 0xffff;
        ip = 0;
        flags = FLAGS_FIXED;
        shadow = 0;
        pendingNonMaskableInterrupt.set(false);
        halted = trapPending = repeating = busLocked = false;
        prefetch.reset(segments[CS], ip);
    }

    int address() { return physical(segments[CS], ip); }

    void goTo(int address) {
        if (((address - (segments[CS] << 4)) & ADDRESS_MASK) > 0xffff) segments[CS] = address >>> 4;
        ip = (address - (segments[CS] << 4)) & 0xffff;
        halted = false;
        repeating = false;
        prefetch.reset(segments[CS], ip);
    }

    boolean stopped() { return halted && !flag(IF) && !trapPending && !pendingNonMaskableInterrupt.get(); }

    boolean isRepeating() { return repeating; }

    void requestNonMaskableInterrupt() { pendingNonMaskableInterrupt.set(true); }

    boolean doInterrupt(IntSupplier externalInterrupt) {
        beginTiming();
        if (shadow == STACK_SEGMENT_SHADOW) return false;
        boolean nonMaskable = pendingNonMaskableInterrupt.get() && pendingNonMaskableInterrupt.getAndSet(false);
        if (nonMaskable || trapPending) {
            interrupt(nonMaskable ? 2 : 1);
            finishTiming(50);
            return true;
        }
        if (shadow != 0 || !flag(IF)) return false;
        int vector = externalInterrupt.getAsInt();
        if (vector < 0) vector = bus.acknowledgeInterrupt();
        if (vector < 0) return false;
        dataTransfer(false);
        dataTransfer(false);
        interrupt(vector);
        finishTiming(61);
        return true;
    }

    int elapsed() { return cycles; }

    void restorePrefetch(byte[] contents) {
        prefetch.reset(segments[CS], ip, contents);
    }

    int firstInstructionByteClock() { return firstInstructionByte; }

    int clocksUntilNextInstructionByte() {
        int before = cycles;
        prefetch.awaitByte();
        return cycles - before;
    }

    void dispatch() {
        beginTiming();
        if (halted) {
            for (int i = 0; i < 16; i++) {
                if (!grantBusCycle()) advanceCycles(1);
            }
            return;
        }
        shadow = 0;
        boolean trace = flag(TF);
        interrupted = false;
        int start = ip;
        if (repeating) ip = repeatExit;
        else instruction.read(fetchByte);
        int opcode = instruction.opcode;
        busLocked = instruction.lock || (opcode & 0xfe) == 0x86 && instruction.mode != 3;
        try {
            DispatchTables.OPCODES[opcode].run(this, (opcode & 1) != 0, start);
            if (narrowBus && redirected && (opcode == 0xeb || opcode >= 0x70 && opcode <= 0x7f)) {
                finishShortBranch();
            } else if ((opcodeTiming & EXPLICIT_TIMING) == 0
                    && !hasTimedMemoryRead() && !hasTimedRegisterMultiplyOrDivide()) {
                finishTiming(instructionClocks());
            }
        } finally {
            busLocked = false;
        }
        trapPending = !interrupted && trace;
    }

    private void beginTiming() {
        cycles = executionClocks = addressingClocks = extraClocks = 0;
        redirected = stalledOnOperandFetch = false;
    }

    private void advanceCycles(int amount) {
        cycles += amount;
        bus.advance(amount);
    }

    private boolean grantBusCycle() {
        if (busLocked || !bus.isBusRequested()) return false;
        cycles++;
        bus.grantBusCycle();
        return true;
    }

    private void work(int clocks) {
        executionClocks += clocks;
        prefetch.advance(clocks);
    }

    private void workUntil(int clock) {
        work(Math.max(0, clock - cycles));
    }

    private void dataTransfer(boolean extra) {
        dataTransfer(extra, false);
    }

    private void dataTransfer(boolean extra, boolean overlapT4) {
        dataTransfer(extra, overlapT4, 0);
    }

    private void dataTransfer(boolean extra, boolean overlapT4, int waitStates) {
        prefetch.finishTransfer();
        while (grantBusCycle()) {
            // External bus activity consumes clocks before this transfer can start.
        }
        advanceCycles(3 + waitStates);
        while (!bus.isReady()) advanceCycles(1);
        if (overlapT4) prefetch.finishDataTransferNextClock();
        else advanceCycles(1);
        if (!extra) executionClocks += overlapT4 ? 3 : 4;
    }

    private void finishTiming(int budget) {
        int remaining = Math.max(0, budget - executionClocks);
        if (redirected) {
            finishRedirect(remaining);
        } else if (halted) {
            advanceCycles(remaining);
        } else {
            work(remaining);
        }
    }

    private void finishRedirect(int remaining) {
        // A transfer already on the bus completes before the new instruction stream can start.
        int firstFetch = Math.min(4, remaining);
        work(remaining - firstFetch);
        prefetch.finishTransfer();
        prefetch.reset(segments[CS], ip);
        work(firstFetch);
    }

    private void finishShortBranch() {
        // The 8088 suspends sequential prefetch while redirecting. A branch whose displacement
        // stalled has a different restart point than one that starts with its bytes queued.
        prefetch.suspend();
        int conditionalPrefixClocks = instruction.opcode == 0xeb ? 0 : 4 * instruction.prefixes;
        int restart = stalledOnOperandFetch ? lastInstructionByte + 10 : firstInstructionByte + 13 + conditionalPrefixClocks;
        finishRedirect(Math.max(0, restart - cycles) + 4);
    }

    private int instructionClocks() {
        int op = instruction.opcode;
        boolean memoryOperand = instruction.mode != 3;
        int budget = memoryOperand ? EmulatorTables.MEMORY_CLOCKS[op] : EmulatorTables.REGISTER_CLOCKS[op];
        int prefixClocks = 2 * instruction.prefixes;
        if ((opcodeTiming & PREFIXED_WORD_ALU) != 0 && narrowBus && prefixClocks != 0) prefixClocks++;
        if (op >= 0x70 && op <= 0x7f && redirected) budget = 16;
        else if (op >= 0x80 && op <= 0x83 && instruction.reg == 7 && memoryOperand) budget = 10;
        else if (op == 0xce && interrupted) budget = 53;
        else if (op == 0xf6 || op == 0xf7) {
            int kind = instruction.reg;
            budget = (op == 0xf6 ? EmulatorTables.UNARY_BYTE_CLOCKS : EmulatorTables.UNARY_WORD_CLOCKS)[kind];
            if (memoryOperand) budget += kind < 2 ? 6 : kind < 4 ? 13 : 6;
        } else if (op == 0xfe || op == 0xff) {
            budget = (memoryOperand ? EmulatorTables.CONTROL_MEMORY_CLOCKS : EmulatorTables.CONTROL_REGISTER_CLOCKS)[instruction.reg];
        }
        return budget + prefixClocks + addressingClocks + extraClocks;
    }

    void I_PUSH_SEG(boolean word, int start) {
        int op = instruction.opcode;
        pushInstruction(segments[(op >>> 3) & 3]);
    }

    void I_POP_SEG(boolean word, int start) {
        int op = instruction.opcode;
        setSegment((op >>> 3) & 3, op == 0x0f ? pop() : popInstruction());
    }

    void I_DAA(boolean word, int start) {
        decimal(false);
    }

    void I_DAS(boolean word, int start) {
        decimal(true);
    }

    void I_AAA(boolean word, int start) {
        ascii(false);
    }

    void I_AAS(boolean word, int start) {
        ascii(true);
    }

    void I_ALU_RM_IMM(boolean word, int start) {
        int op = instruction.opcode;
        Instruction in = instruction;
        locate();
        int rhs = op == 0x83 ? (byte) in.immediate & 0xffff : in.immediate;
        int value = alu(in.reg, operand(word), rhs, word);
        if (in.reg != 7) operand(word, value);
    }

    void I_TEST_RM_REG(boolean word, int start) {
        Instruction in = instruction;
        boolean timed = hasTimedMemoryRead();
        int value = readOperand(word, timed);
        alu(4, value, getReg(in.reg, word), word);
        if (timed) work(3);
    }

    void I_XCHG_RM_REG(boolean word, int start) {
        Instruction in = instruction;
        locate();
        int value = operand(word);
        operand(word, getReg(in.reg, word));
        putReg(in.reg, word, value);
    }

    void I_MOV_RM_REG(boolean word, int start) {
        Instruction in = instruction;
        locate(); operand(word, getReg(in.reg, word));
    }

    void I_MOV_REG_RM(boolean word, int start) {
        boolean timed = hasTimedMemoryRead();
        putReg(instruction.reg, word, readOperand(word, timed));
        if (timed) work(narrowBus ? 1 : 2);
    }

    private int readTimedOperand(boolean word) {
        locateAddress();
        if (narrowBus) {
            int busClock = memoryLoadBusClock();
            if ((opcodeTiming & ALU_MEMORY_READ) != 0) busClock--;
            waitForDataRequest(busClock);
        } else {
            waitForWideRead();
        }
        int value = operand(word);
        prefetch.resume();
        return value;
    }

    private void waitForDataRequest(int dataClock) {
        waitForDataRequest(dataClock, 3, false);
    }

    private void waitForWideDataRequest(int dataClock, boolean handoffClock) {
        waitForDataRequest(dataClock, 2, handoffClock);
    }

    private void waitForDataRequest(int dataClock, int prefetchMargin, boolean handoffClock) {
        // A code fetch can start before the EU requests the bus.
        int suspendClock = dataClock - prefetchMargin;
        workUntil(suspendClock);
        prefetch.suspend();
        // On these paths, a fetch completing one clock before the request adds a BIU handoff clock.
        if (handoffClock && cycles == suspendClock && prefetch.isFinishingFetch()) {
            work(1);
            if (!prefetch.isFinishingFetch()) dataClock++;
        }
        workUntil(dataClock);
    }

    private boolean hasTimedMemoryRead() {
        return instruction.mode != 3 && usesTimedMemoryRead(instruction.reg);
    }

    private boolean usesTimedMemoryRead(int extension) {
        return (opcodeTiming & MEMORY_READ_TIMING) != 0
                || (opcodeTiming & MULTIPLY_DIVIDE_GROUP) != 0 && narrowBus && extension >= 4;
    }

    private boolean hasTimedRegisterMultiplyOrDivide() {
        return (opcodeTiming & MULTIPLY_DIVIDE_GROUP) != 0 && narrowBus && instruction.reg >= 5 && instruction.mode == 3;
    }

    private int memoryLoadBusClock() {
        int mode = instruction.mode;
        int rm = instruction.rm;
        int addressClock = modRmFetchClock + (rm < 4 ? 10 : 8);
        if (mode == 0) {
            if (rm != 6) return addressClock;
            int afterDisplacement = lastByteStalled || instruction.prefixes != 0 ? 6 : 5;
            // A prefetched ModR/M can reach the address calculation before the high displacement
            // has arrived. A prefixed instruction then waits one more clock to use that byte.
            if (instruction.prefixes != 0 && !modRmFetchStalled && lastByteStalled) afterDisplacement++;
            return Math.max(addressClock, lastInstructionByte + afterDisplacement);
        }
        int afterDisplacement = mode == 2 ? 6 : rm == 1 || rm == 2 ? 7 : 8;
        return Math.max(addressClock + 4, lastInstructionByte + afterDisplacement);
    }

    private void waitForWideRead() {
        int mode = instruction.mode;
        int rm = instruction.rm;
        if (mode == 0 && rm != 6) {
            waitForWideDataRequest(modRmFetchClock + EmulatorTables.EFFECTIVE_CLOCKS[rm] + 1, true);
            return;
        }
        int operandClocks = mode == 0 ? 4 : mode == 1 ? 6 : 5;
        int dataClock = lastInstructionByte + operandClocks;
        if (mode == 2 && rm >= 4 && wideDisplacementAtFetchEnd) {
            workUntil(dataClock + 1);
        } else {
            waitForDataRequest(dataClock, mode == 2 ? wideReadPrefetchMargin : 2, false);
        }
    }

    void I_MOV_RM_SEG(boolean word, int start) {
        Instruction in = instruction;
        locate(); operand(true, segments[in.reg & 3]);
    }

    void I_LEA(boolean word, int start) {
        Instruction in = instruction;
        requireMemory(); locate(); general[in.reg] = effectiveOffset;
    }

    void I_MOV_SEG_RM(boolean word, int start) {
        Instruction in = instruction;
        locate(); setSegment(in.reg & 3, operand(true));
    }

    void I_POP_RM(boolean word, int start) {
        locate(); operand(true, pop());
    }

    void I_NOP(boolean word, int start) {}

    void I_CBW(boolean word, int start) {
        general[AX] = (byte) general[AX] & 0xffff;
    }

    void I_CWD(boolean word, int start) {
        general[DX] = (short) general[AX] < 0 ? 0xffff : 0;
    }

    void I_CALL_FAR_IMM(boolean word, int start) {
        Instruction in = instruction;
        int saveSegment = !narrowBus && !delayedDirectBranch ? 10 : 8;
        workUntil(farOperandClock() + saveSegment);
        callFarTimed(in.second, in.immediate);
    }

    private void callFarTimed(int segment, int target) {
        int returnAddress = ip;
        push(segments[CS]);
        jump(segment, target);
        // The target fetch precedes the final stack write, which ends at T3 for the EU.
        finishRedirect(9);
        push(returnAddress, true);
    }

    void I_PUSHF(boolean word, int start) {
        pushInstruction(flags);
    }

    void I_POPF(boolean word, int start) {
        flags = (popInstruction() & FLAGS_MASK) | FLAGS_FIXED;
    }

    void I_SAHF(boolean word, int start) {
        flags = (flags & 0xff00) | (getReg(4, false) & 0xd5) | 2;
    }

    void I_LAHF(boolean word, int start) {
        putReg(4, false, flags);
    }

    void I_MOV_ACC_MEM(boolean word, int start) {
        if (narrowBus) workUntil(lastInstructionByte + 4);
        else work(3);
        int value = read(segment(DS), instruction.immediate, word, narrowBus);
        if (narrowBus) prefetch.resume();
        putReg(AX, word, value);
    }

    void I_MOV_MEM_ACC(boolean word, int start) {
        Instruction in = instruction;
        work(3);
        write(segment(DS), in.immediate, word, getReg(AX, word));
        if (narrowBus) prefetch.resume();
    }

    void I_TEST_ACC_IMM(boolean word, int start) {
        Instruction in = instruction;
        alu(4, getReg(AX, word), in.immediate, word);
    }

    void I_RET(boolean word, int start) {
        int op = instruction.opcode;
        boolean far = (op & 8) != 0;
        boolean immediate = (op & 1) == 0;
        startReturnRead(far, immediate);
        int target = pop();
        int segment = far ? popReturnSegment() : segments[CS];
        jump(segment, target);
        general[SP] = (general[SP] + instruction.immediate) & 0xffff;
        finishRedirect(far ? 7 : immediate ? 9 : 8);
    }

    void I_LOAD_FAR_POINTER(boolean word, int start) {
        int op = instruction.opcode;
        Instruction in = instruction;
        requireMemory();
        locate();
        general[in.reg] = read(effectiveSegment, effectiveOffset, true);
        segments[op == 0xc4 ? ES : DS] = read(effectiveSegment, effectiveOffset + 2, true);
    }

    void I_MOV_RM_IMM(boolean word, int start) {
        Instruction in = instruction;
        locate(); operand(word, in.immediate);
    }

    void I_INT3(boolean word, int start) {
        interrupt(3);
    }

    void I_INT(boolean word, int start) {
        Instruction in = instruction;
        interrupt(in.immediate);
    }

    void I_INTO(boolean word, int start) {
        if (flag(OF)) interrupt(4);
    }

    void I_IRET(boolean word, int start) {
        startReturnRead(true, false);
        int target = pop();
        jump(popReturnSegment(), target);
        work(4);
        flags = (pop() & FLAGS_MASK) | FLAGS_FIXED;
        finishRedirect(5);
    }

    private void startReturnRead(boolean far, boolean immediate) {
        int stalledOpcode = narrowBus && lastByteStalled ? 1 : 0;
        if (far && !immediate) {
            // Far returns leave room for a sequential fetch before requesting the stack bus cycle.
            workUntil(lastInstructionByte + 3 + stalledOpcode);
        }
        prefetch.suspend();
        int stackClock = immediate ? 5 : (far ? 6 : 4) + stalledOpcode;
        workUntil(lastInstructionByte + stackClock);
    }

    private int popReturnSegment() {
        // The EU advances from the saved IP to the saved CS while the bus is idle.
        work(5);
        return pop();
    }

    void I_AAM(boolean word, int start) {
        Instruction in = instruction;
        if (in.immediate == 0) {
            resultFlags(0, false);
            interrupt(0);
        } else {
            int al = getReg(AX, false);
            general[AX] = (al / in.immediate << 8) | (al % in.immediate);
            resultFlags(general[AX] & 0xff, false);
        }
    }

    void I_AAD(boolean word, int start) {
        Instruction in = instruction;
        general[AX] = ((general[AX] >>> 8) * in.immediate + general[AX]) & 0xff;
        resultFlags(general[AX], false);
    }

    void I_SALC(boolean word, int start) {
        putReg(AX, false, flag(CF) ? 0xff : 0);
    }

    void I_XLAT(boolean word, int start) {
        int address = (general[BX] + getReg(AX, false)) & 0xffff;
        putReg(AX, false, read(segment(DS), address, false));
    }

    void I_ESC(boolean word, int start) {
        Instruction in = instruction;
        if (in.mode != 3) { locate(); read(effectiveSegment, effectiveOffset, true); } // No 8087 installed.
    }

    void I_LOOP(boolean word, int start) {
        int op = instruction.opcode;
        general[CX] = (general[CX] - 1) & 0xffff;
        boolean taken = general[CX] != 0 && (op == 0xe2 || flag(ZF) == (op == 0xe1));
        finishLoop(taken);
    }

    void I_JCXZ(boolean word, int start) {
        finishLoop(general[CX] == 0);
    }

    private void finishLoop(boolean taken) {
        int kind = instruction.opcode & 3;
        if (!taken) {
            work(LOOP_FALLTHROUGH_CLOCKS[kind]);
            return;
        }
        int clocks = LOOP_TAKEN_CLOCKS[kind];
        if (narrowBus && loopOpcodeStalled) {
            clocks = 14;
        } else {
            // LOOPcc and JCXZ can start one more sequential fetch while resolving the condition.
            work(kind == 2 ? 1 : 3);
            if (narrowBus && instruction.prefixes != 0) clocks = 15;
        }
        prefetch.suspend();
        branch((byte) instruction.immediate);
        redirectAfterOperand(lastInstructionByte, clocks);
    }

    void I_IN(boolean word, int start) {
        int op = instruction.opcode;
        Instruction in = instruction;
        waitForInputOrPop();
        putReg(AX, word, input(op < 0xe8 ? in.immediate : general[DX], word));
        prefetch.resume();
    }

    void I_OUT(boolean word, int start) {
        int op = instruction.opcode;
        Instruction in = instruction;
        if (narrowBus && lastByteStalled) {
            prefetch.suspend();
            work(4);
        } else if (!narrowBus && op >= 0xec) {
            waitForWideDataRequest(lastInstructionByte + 5, false);
        } else {
            waitForDataRequest(lastInstructionByte + 6);
        }
        output(op < 0xe8 ? in.immediate : general[DX], word, general[AX]);
        prefetch.resume();
    }

    void I_CALL(boolean word, int start) {
        int target = (ip + (short) instruction.immediate) & 0xffff;
        callNearTimed(target, lastInstructionByte, delayedDirectBranch ? 13 : 11);
    }

    private void callNearTimed(int target, int operandClock, int clocks) {
        int returnAddress = ip;
        jump(segments[CS], target);
        // As with a far call, the target fetch precedes the final stack write.
        redirectAfterOperand(operandClock, clocks);
        push(returnAddress, true);
    }

    void I_JMP_NEAR(boolean word, int start) {
        Instruction in = instruction;
        branch((short) in.immediate);
        redirectAfterOperand(lastInstructionByte, delayedDirectBranch ? 14 : 12);
    }

    void I_JMP_FAR(boolean word, int start) {
        Instruction in = instruction;
        jump(in.second, in.immediate);
        redirectAfterOperand(farOperandClock(), narrowBus || delayedDirectBranch ? 12 : 10);
    }

    private int farOperandClock() {
        // A stall while draining a primed 8088 queue adds a decode clock on the far operand.
        return lastInstructionByte + (narrowBus && firstInstructionByte == 0 && stalledOnOperandFetch ? 1 : 0);
    }

    private void redirectAfterOperand(int operandClock, int clocks) {
        finishRedirect(Math.max(4, operandClock + clocks - cycles));
    }

    void I_JMP_SHORT(boolean word, int start) {
        Instruction in = instruction;
        branch((byte) in.immediate);
    }

    void I_HLT(boolean word, int start) {
        halted = true;
    }

    void I_CMC(boolean word, int start) {
        flags ^= CF;
    }

    void I_UNARY(boolean word, int start) {
        boolean memoryOperand = hasTimedMemoryRead();
        if (!memoryOperand && !hasTimedRegisterMultiplyOrDivide()) {
            unary(word);
            return;
        }
        int kind = instruction.reg;
        int value = memoryOperand ? readTimedOperand(word) : operand(word);
        int operandClock = memoryOperand ? cycles : lastInstructionByte;
        if (kind >= 6) {
            divide(value, word, kind == 7, operandClock);
            return;
        }
        multiply(value, word, kind == 5);
        int clocks = (word ? EmulatorTables.UNARY_WORD_CLOCKS : EmulatorTables.UNARY_BYTE_CLOCKS)[kind];
        workUntil(operandClock + clocks + extraClocks - (memoryOperand ? 2 : 1));
    }

    void I_CLC(boolean word, int start) {
        flags &= ~CF;
    }

    void I_STC(boolean word, int start) {
        flags |= CF;
    }

    void I_CLI(boolean word, int start) {
        flags &= ~IF;
    }

    void I_STI(boolean word, int start) {
        if (!flag(IF)) shadow = INTERRUPT_SHADOW;
        flags |= IF;
    }

    void I_CLD(boolean word, int start) {
        flags &= ~DF;
    }

    void I_STD(boolean word, int start) {
        flags |= DF;
    }

    void I_CONTROL_BYTE(boolean word, int start) {
        DispatchTables.CONTROL_BYTE[instruction.reg].run(this, false, start);
    }

    void I_CONTROL_WORD(boolean word, int start) {
        DispatchTables.CONTROL_WORD[instruction.reg].run(this, true, start);
    }

    void I_INVALID(boolean word, int start) {
        throw invalid();
    }

    void I_INC_REG(boolean word, int start) {
        incDecRegister(false);
    }

    void I_DEC_REG(boolean word, int start) {
        incDecRegister(true);
    }

    void I_PUSH(boolean word, int start) {
        int r = instruction.opcode & 7;
        pushInstruction(r == SP ? general[SP] - 2 : general[r]);
    }

    void I_POP(boolean word, int start) {
        general[instruction.opcode & 7] = popInstruction();
    }

    void I_JMP_COND(boolean word, int start) {
        if (condition(instruction.opcode & 15)) branch((byte) instruction.immediate);
    }

    void I_MOV_REG_IMM(boolean word, int start) {
        putReg(instruction.opcode & 7, (instruction.opcode & 8) != 0, instruction.immediate);
    }

    void I_ALU_ACC_IMM(boolean word, int start) {
        int kind = instruction.opcode >>> 3;
        int result = alu(kind, getReg(AX, word), instruction.immediate, word);
        if (kind != 7) putReg(AX, word, result);
    }

    void I_ALU_REG_RM(boolean word, int start) {
        int kind = instruction.opcode >>> 3;
        boolean timed = hasTimedMemoryRead();
        boolean toRegister = (instruction.opcode & 2) != 0;
        int registerValue = getReg(instruction.reg, word);
        int operandValue = readOperand(word, timed);
        int result = toRegister ? alu(kind, registerValue, operandValue, word) : alu(kind, operandValue, registerValue, word);
        if (kind == 7 || toRegister) {
            if (kind != 7) putReg(instruction.reg, word, result);
            if (timed) work(3);
        } else if (timed) {
            // Prefetch may fill up to two slots while the EU prepares the write-back.
            work(7);
            write(effectiveSegment, effectiveOffset, word, result, true);
        } else {
            operand(word, result);
        }
    }

    private int readOperand(boolean word, boolean timed) {
        if (timed) return readTimedOperand(word);
        locate();
        return operand(word);
    }

    private void incDecRegister(boolean decrement) {
        int r = instruction.opcode & 7;
        general[r] = increment(general[r], decrement, true);
    }

    void I_XCHG(boolean word, int start) {
        int r = instruction.opcode & 7;
        int other = general[r];
        general[r] = general[AX];
        general[AX] = other;
    }

    void I_INC_RM(boolean word, int start) {
        locate();
        operand(word, increment(operand(word), false, word));
    }

    void I_DEC_RM(boolean word, int start) {
        locate();
        operand(word, increment(operand(word), true, word));
    }

    void I_JMP_RM(boolean word, int start) {
        locate();
        jump(segments[CS], operand(true));
    }

    void I_JMP_FAR_RM(boolean word, int start) {
        requireMemory();
        locate();
        int target = operand(true);
        jump(read(effectiveSegment, effectiveOffset + 2, true), target);
    }

    void I_PUSH_RM(boolean word, int start) {
        locate();
        int value = operand(true);
        push(instruction.mode == 3 && instruction.rm == SP ? value - 2 : value);
    }

    void I_CALL_RM(boolean word, int start) {
        if (instruction.mode == 3) {
            int clocks = 12;
            if (lastByteStalled) {
                clocks = 13;
            } else {
                boolean fetching = prefetch.isFetching();
                boolean finishesNextClock = prefetch.isFinishingFetch();
                work(2);
                if (prefetch.fetchExtendsPastNextClock() && (!fetching || finishesNextClock)) clocks = 15;
                else if (fetching) clocks = 13;
            }
            prefetch.suspend();
            callNearTimed(getReg(instruction.rm, true), lastInstructionByte, clocks);
            return;
        }
        int target = readTimedOperand(true);
        int operandClock = cycles;
        callNearTimed(target, operandClock, allowOneSequentialFetch() ? 14 : 12);
    }

    void I_CALL_FAR_RM(boolean word, int start) {
        requireMemory();
        int target = readTimedOperand(true);
        work(allowOneSequentialFetch() ? 5 : 4);
        int segment = read(effectiveSegment, effectiveOffset + 2, true);
        prefetch.resume();
        work(allowOneSequentialFetch() ? 8 : 5);
        callFarTimed(segment, target);
    }

    private boolean allowOneSequentialFetch() {
        work(1);
        prefetch.suspend();
        return prefetch.isFetching();
    }

    private void unary(boolean word) {
        locate();
        int value = operand(word);
        switch (instruction.reg) {
            case 0: case 1: alu(4, value, instruction.immediate, word); break;
            case 2: operand(word, ~value); break;
            case 3: operand(word, alu(5, 0, value, word)); break;
            case 4: case 5: multiply(value, word, instruction.reg == 5); break;
            case 6: case 7: divide(value, word, instruction.reg == 7); break;
            default: throw invalid();
        }
    }

    private void multiply(int value, boolean word, boolean signed) {
        int accumulator = getReg(AX, word);
        int product = signed ? signed(accumulator, word) * signed(value, word) : accumulator * value;
        // The multiply microcode uses the REP latch to track the result sign.
        if (instruction.repeat != 0) product = -product;
        if (word) {
            general[AX] = product & 0xffff;
            general[DX] = product >>> 16;
        } else {
            general[AX] = product & 0xffff;
        }
        boolean overflow = signed ? product != signed(product, word) : (product & ~mask(word)) != 0;
        setFlag(CF, overflow);
        setFlag(OF, overflow);
        if (signed && narrowBus) {
            int left = signed(accumulator, word);
            int right = signed(value, word);
            int signs = (left < 0 ? 2 : 0) | (right < 0 ? 1 : 0);
            extraClocks += Integer.bitCount(Math.abs(left)) + EmulatorTables.SIGNED_MULTIPLY_CLOCKS[signs];
            if (overflow) extraClocks--;
            if (signs == 1 && value == (mask(word) + 1) / 2) extraClocks--;
        } else if (signed) {
            extraClocks += Integer.bitCount(accumulator & (mask(word) >>> 1));
            extraClocks += (signed(accumulator, word) < 0 ? 5 : 0) + (signed(value, word) < 0 ? 5 : 0);
        } else {
            // Unsigned MUL adds a clock for each set multiplier bit and skips a clock when the high half is nonzero.
            extraClocks += Integer.bitCount(accumulator) - (overflow ? 1 : 0);
        }
    }

    private void divide(int value, boolean word, boolean signed) {
        divide(value, word, signed, -1);
    }

    private void divide(int value, boolean word, boolean signed, int operandClock) {
        long dividend = word ? (long) general[DX] << 16 | general[AX] : general[AX];
        long divisor = signed ? signed(value, word) : value;
        if (signed) dividend = word ? (int) dividend : (short) dividend;
        long quotient = divisor == 0 ? 0 : dividend / divisor;
        int limit = signed ? mask(word) >>> 1 : mask(word);
        boolean fault = divisor == 0 || quotient > limit || quotient < -limit;
        if (operandClock >= 0) {
            timeDivision(dividend, divisor, quotient, word, signed, fault, operandClock);
        } else if (fault) {
            interrupt(0);
        } else {
            extraClocks += Integer.bitCount((int) Math.abs(quotient));
            if (signed) extraClocks += (dividend < 0 ? 4 : 0) + (divisor < 0 ? 2 : 0);
        }
        if (fault) return;
        if (signed && instruction.repeat != 0) quotient = -quotient;
        putReg(AX, word, (int) quotient);
        putReg(word ? DX : 4, word, (int) (dividend % divisor));
    }

    private void timeDivision(long dividend, long divisor, long quotient, boolean word, boolean signed,
                              boolean fault, int operandClock) {
        int width = word ? 16 : 8;
        int signClocks = (dividend < 0 ? 4 : 0) - (divisor < 0 ? 1 : 0);
        long numerator = Math.abs(dividend);
        long denominator = Math.abs(divisor);
        boolean earlyFault = (numerator >>> width) >= denominator;
        int variableClocks = earlyFault ? 0 : divisionLoopClocks(numerator, denominator, Math.abs(quotient), width);
        if (fault) {
            int beforeInterrupt = !signed ? 17 : (earlyFault ? 27 : word ? 162 : 98) + signClocks;
            int firstVectorRead = operandClock + beforeInterrupt + variableClocks + (instruction.mode == 3 ? 1 : 0);
            waitForDataRequest(firstVectorRead);
            interrupt(0);
            // The 8088 needs 40 bus clocks to read the vector and push FLAGS, CS, and IP.
            // From the first vector transfer to the next opcode the hardware takes 60 clocks.
            finishRedirect(20);
        } else {
            int base = signed ? (word ? 164 : 100) : (word ? 143 : 79);
            if (instruction.mode != 3) base--;
            workUntil(operandClock + base + variableClocks + signClocks);
        }
    }

    private static int divisionLoopClocks(long dividend, long divisor, long quotient, int width) {
        int clocks = Long.bitCount(quotient) + 2 * (int) (quotient & 1);
        long highBit = 1L << width;
        if (divisor <= highBit / 2) return clocks;

        // The shifted remainder can overflow the temporary register for large divisors.
        // That carry lets the divide microcode skip one step of the trial subtraction.
        long remainder = dividend >>> width;
        for (int bit = width - 1; bit >= 0; bit--) {
            remainder = (remainder << 1) | ((dividend >>> bit) & 1);
            if (remainder >= highBit) clocks--;
            if (remainder >= divisor) remainder -= divisor;
        }
        return clocks;
    }

    void I_STRING(boolean word, int start) {
        int repeat = instruction.repeat;
        if (repeat != 0 && general[CX] == 0) {
            work(6);
            return;
        }
        int opcode = instruction.opcode & 0xfe;
        int operation = (opcode - 0xa4) >>> 1;
        if (!repeating) startStringTransfer(operation, repeat != 0);
        int source = segment(DS);
        int destination = segments[ES];
        int delta = (flag(DF) ? -1 : 1) * (word ? 2 : 1);
        switch (opcode) {
            case 0xa4: case 0xa6: {
                int value = read(source, general[SI], word);
                prefetch.resume();
                boolean move = opcode == 0xa4;
                boolean extraClock = narrowBus && !repeating && (lastByteStalled
                        || repeat == 0 && instruction.prefixes != 0);
                waitForDataRequest(cycles + (move && !extraClock ? 3 : 4));
                if (move) write(destination, general[DI], word, value);
                else alu(7, value, read(destination, general[DI], word), word);
                general[SI] = (general[SI] + delta) & 0xffff;
                general[DI] = (general[DI] + delta) & 0xffff;
                break;
            }
            case 0xaa:
                write(destination, general[DI], word, getReg(AX, word));
                general[DI] = (general[DI] + delta) & 0xffff;
                break;
            case 0xac:
                putReg(AX, word, read(source, general[SI], word));
                general[SI] = (general[SI] + delta) & 0xffff;
                break;
            case 0xae:
                alu(7, getReg(AX, word), read(destination, general[DI], word), word);
                general[DI] = (general[DI] + delta) & 0xffff;
                break;
            default: throw invalid();
        }
        prefetch.resume();
        boolean comparisonEndedRepeat = (opcode == 0xa6 || opcode == 0xae) && flag(ZF) != (repeat == 0xf3);
        repeating = repeat != 0 && --general[CX] != 0 && !comparisonEndedRepeat;
        if (repeating) {
            repeatExit = ip;
            ip = start;
            waitForDataRequest(cycles + EmulatorTables.REPEAT_NEXT_ITERATION[operation]);
        } else if (repeat != 0) {
            work(EmulatorTables.REPEAT_FINISH[operation] - (comparisonEndedRepeat ? 1 : 0));
        } else {
            work(EmulatorTables.STRING_FINISH[operation]);
        }
    }

    private void startStringTransfer(int operation, boolean repeat) {
        int clocks = repeat ? EmulatorTables.REPEAT_FIRST_TRANSFER[operation] : EmulatorTables.STRING_FIRST_TRANSFER[operation];
        if (narrowBus) {
            boolean comparesMemoryPair = operation == 1;
            boolean extraClock = repeat ? lastByteStalled && !comparesMemoryPair
                    : lastByteStalled == comparesMemoryPair;
            if (extraClock) clocks++;
            waitForDataRequest(lastInstructionByte + clocks);
        } else {
            waitForWideDataRequest(lastInstructionByte + clocks, !repeat && operation != 1);
        }
    }

    void I_SHIFT(boolean word, int start) {
        int count = (instruction.opcode & 2) == 0 ? 1 : general[CX] & 0xff;
        locate();
        int value = operand(word);
        if (count == 0) return;
        int mask = mask(word);
        int operation = instruction.reg;
        if ((instruction.opcode & 2) != 0) extraClocks += 4 * count;
        if (operation == 6) {
            operand(word, mask); // SETMO, or SETMOC when CL is nonzero
            flags &= ~(CF | OF | AF);
            resultFlags(mask, word);
            return;
        }
        int high = (mask + 1) >>> 1;
        int original = value;
        boolean carry = flag(CF);
        for (int i = 0; i < count; i++) {
            boolean lowBit = (value & 1) != 0;
            boolean highBit = (value & high) != 0;
            switch (operation) {
                case 0: value = (value << 1) | (highBit ? 1 : 0); carry = highBit; break;
                case 1: value = (value >>> 1) | (lowBit ? high : 0); carry = lowBit; break;
                case 2: value = (value << 1) | (carry ? 1 : 0); carry = highBit; break;
                case 3: value = (value >>> 1) | (carry ? high : 0); carry = lowBit; break;
                case 4: value <<= 1; carry = highBit; break;
                case 5: value >>>= 1; carry = lowBit; break;
                default: value = (value >>> 1) | (value & high); carry = lowBit; break;
            }
            value &= mask;
        }
        if (operation >= 4) resultFlags(value, word);
        setFlag(CF, carry);
        if (count == 1) {
            boolean msb = (value & high) != 0;
            boolean overflow;
            switch (operation) {
                case 1: case 3: overflow = msb ^ ((value & (high >>> 1)) != 0); break;
                case 5: overflow = (original & high) != 0; break;
                case 7: overflow = false; break;
                default: overflow = msb ^ carry; break;
            }
            setFlag(OF, overflow);
        }
        operand(word, value);
    }

    private void ascii(boolean subtract) {
        int ax = general[AX];
        boolean adjust = (ax & 15) > 9 || flag(AF);
        int al = ax & 0xff;
        int ah = ax >>> 8;
        if (adjust) {
            al += subtract ? -6 : 6;
            ah += subtract ? -1 : 1;
        }
        general[AX] = ((ah & 0xff) << 8) | (al & 0x0f);
        setFlag(AF, adjust);
        setFlag(CF, adjust);
    }

    private void decimal(boolean subtract) {
        int original = getReg(AX, false);
        int result = original;
        boolean auxiliary = flag(AF);
        boolean adjustLow = (original & 15) > 9 || auxiliary;
        boolean adjustHigh = original > (auxiliary ? 0x9f : 0x99) || flag(CF);
        if (adjustLow) result += subtract ? -6 : 6;
        setFlag(CF, adjustHigh);
        if (adjustHigh) result += subtract ? -0x60 : 0x60;
        result &= 0xff;
        putReg(AX, false, result);
        resultFlags(result, false);
        setFlag(AF, adjustLow);
    }

    private int increment(int value, boolean decrement, boolean word) {
        boolean carry = flag(CF);
        int result = alu(decrement ? 5 : 0, value, 1, word);
        setFlag(CF, carry);
        return result;
    }

    private int alu(int kind, int left, int right, boolean word) {
        int full;
        switch (kind) {
            case 1: full = left | right; break;
            case 4: full = left & right; break;
            case 6: full = left ^ right; break;
            default:
                int limit = mask(word);
                int sign = (limit + 1) >>> 1;
                boolean subtract = kind == 3 || kind == 5 || kind == 7;
                int extra = kind == 2 || kind == 3 ? flags & CF : 0;
                full = subtract ? left - right - extra : left + right + extra;
                int differing = left ^ right;
                setFlag(OF, ((subtract ? differing : ~differing) & (left ^ full) & sign) != 0);
                setFlag(CF, (full & ~limit) != 0);
                setFlag(AF, ((differing ^ full) & 0x10) != 0);
                int result = full & limit;
                resultFlags(result, word);
                return result;
        }
        flags &= ~(CF | OF | AF);
        resultFlags(full, word);
        return full;
    }

    private void resultFlags(int result, boolean word) {
        int next = EmulatorTables.SZP[result & 0xff];
        if (word) {
            int high = EmulatorTables.SZP[result >>> 8];
            next = (high & SF) | (next & PF) | (next & high & ZF);
        }
        flags = (flags & ~(SF | ZF | PF)) | next;
    }


    private boolean condition(int condition) {
        int index = (flags & CF) | ((flags & PF) >>> 1) | ((flags & (SF | ZF)) >>> 4) | ((flags & OF) >>> 7);
        return (EmulatorTables.CONDITIONS[index] & (1 << condition)) != 0;
    }

    private boolean flag(int bit) { return (flags & bit) != 0; }
    private void setFlag(int bit, boolean value) { flags = value ? flags | bit : flags & ~bit; }
    private static int mask(boolean word) { return word ? 0xffff : 0xff; }
    private static int signed(int value, boolean word) { return word ? (short) value : (byte) value; }

    private int getReg(int register, boolean word) {
        if (word) return general[register];
        return (general[register & 3] >>> ((register & 4) << 1)) & 0xff;
    }

    private void putReg(int register, boolean word, int value) {
        if (word) {
            general[register] = value & 0xffff;
        } else {
            int shift = (register & 4) << 1;
            general[register & 3] = (general[register & 3] & ~(0xff << shift)) | ((value & 0xff) << shift);
        }
    }

    private void setSegment(int register, int value) {
        if (register == CS) jump(value, ip);
        else segments[register] = value;
        if (register == SS) shadow = STACK_SEGMENT_SHADOW;
    }

    private int segment(int defaultSegment) {
        return segments[instruction.segment < 0 ? defaultSegment : instruction.segment];
    }

    private void locate() {
        if (instruction.mode == 3) return;
        locateAddress();
        work(addressingClocks);
    }

    private void locateAddress() {
        int rm = instruction.rm;
        boolean direct = instruction.mode == 0 && rm == 6;
        int base = EmulatorTables.EFFECTIVE_BASE[rm];
        int index = EmulatorTables.EFFECTIVE_INDEX[rm];
        int offset = direct ? 0 : general[base] + (index < 0 ? 0 : general[index]);
        int segment = !direct && base == BP ? SS : DS;
        effectiveOffset = (offset + instruction.displacement) & 0xffff;
        effectiveSegment = segment(segment);
        addressingClocks = direct ? 6 : EmulatorTables.EFFECTIVE_CLOCKS[rm] + (instruction.mode == 0 ? 0 : 4);
    }

    private void requireMemory() {
        if (instruction.mode == 3) throw invalid();
    }

    private IllegalArgumentException invalid() {
        return new IllegalArgumentException(String.format("Invalid 8086-family opcode %02X at %04X:%04X",
                instruction.opcode, segments[CS], (ip - instruction.length) & 0xffff));
    }

    private int operand(boolean word) {
        return instruction.mode == 3 ? getReg(instruction.rm, word) : read(effectiveSegment, effectiveOffset, word);
    }

    private void operand(boolean word, int value) {
        if (instruction.mode == 3) putReg(instruction.rm, word, value);
        else write(effectiveSegment, effectiveOffset, word, value);
    }

    private int fetch(int index) {
        int before = cycles;
        int value = prefetch.take();
        lastByteStalled = cycles != before;
        if (index == 0) {
            firstInstructionByte = cycles;
            readingOpcode = true;
        } else {
            stalledOnOperandFetch |= lastByteStalled;
        }
        lastInstructionByte = cycles;
        ip = (ip + 1) & 0xffff;
        work(readingOpcode ? opcodeDecodeClocks(value) : operandDecodeClocks(index - instruction.prefixes, value));
        return value;
    }

    private int opcodeDecodeClocks(int opcode) {
        readingOpcode = Instruction.isPrefix(opcode);
        if (readingOpcode) return 2;

        opcodeTiming = OPCODE_TIMING[opcode];
        if ((opcodeTiming & SUSPEND_ON_DECODE) != 0
                || (opcodeTiming & SUSPEND_ON_STALLED_8088_OPCODE) != 0 && narrowBus && lastByteStalled
                || (opcodeTiming & SUSPEND_ON_UNPREFIXED_QUEUED_OPCODE) != 0 && !lastByteStalled && instruction.prefixes == 0) {
            prefetch.suspend();
        }
        if ((opcodeTiming & LOOP_TIMING) != 0) {
            loopOpcodeStalled = lastByteStalled;
            return 4;
        }
        return (opcodeTiming & TWO_CLOCK_DECODE) != 0 || narrowBus && (opcode & 0xfc) == 0xa0 ? 2 : 1;
    }

    private int operandDecodeClocks(int index, int value) {
        if ((opcodeTiming & LOOP_TIMING) != 0) return 0;
        if ((opcodeTiming & DIRECT_TRANSFER) != 0) {
            if (index == (ENCODING[instruction.opcode] & 7)) {
                delayedDirectBranch = lastByteStalled || prefetch.fetchExtendsPastNextClock();
                prefetch.suspend();
            }
            return 1;
        }
        if (narrowBus && (instruction.opcode & 0xfc) == 0xa0 && index == 2) prefetch.suspendAfterQueueFill();

        boolean callGroup = (opcodeTiming & CONTROL_GROUP) != 0;
        if (index == 1) {
            int extension = (value >>> 3) & 7;
            if (callGroup) {
                opcodeTiming |= CONTROL_EXTENSION_TIMING[extension];
                if ((opcodeTiming & EXPLICIT_TIMING) != 0 && value >= 0xc0) return 0;
            }
            if (value >= 0xc0 || !usesTimedMemoryRead(extension)) return 1;
            modRmFetchClock = cycles;
            modRmFetchStalled = lastByteStalled;
            int rm = value & 7;
            int mode = value >>> 6;
            if (mode != 0) return DISPLACEMENT_DECODE_CLOCKS[rm];
            return rm == 6 ? 2 : 1;
        }
        if (!hasTimedMemoryRead()) return 1;
        if (narrowBus) {
            return instruction.mode == 0 && instruction.rm == 6 && instruction.prefixes != 0 && index == 2 ? 2 : 1;
        }

        if (instruction.mode == 1 && callGroup && prefetch.isFinishingFetch()) {
            prefetch.suspend();
        } else if (instruction.mode == 2 && index == 2) {
            // A fetch finishing during the low byte shortens the window for another fetch.
            wideReadPrefetchMargin = prefetch.isFinishingFetch() ? 3 : 2;
        } else if (instruction.mode == 2 && index == 3) {
            wideDisplacementAtFetchEnd = instruction.rm >= 4 && prefetch.isFinishingFetch();
            if (wideDisplacementAtFetchEnd || callGroup && wideReadPrefetchMargin == 3 && !prefetch.isFetching()) {
                prefetch.suspend();
            }
        }
        return 1;
    }

    private static int physical(int segment, int offset) { return ((segment << 4) + (offset & 0xffff)) & ADDRESS_MASK; }

    private int read(int segment, int offset, boolean word) {
        return read(segment, offset, word, false);
    }

    private int read(int segment, int offset, boolean word, boolean overlapT4) {
        int address = physical(segment, offset);
        boolean split = word && splitWord(address);
        dataTransfer(false, overlapT4 && !split);
        int low = readByte(address);
        if (!word) return low;
        if (split) dataTransfer(true, overlapT4);
        return low | readByte(physical(segment, offset + 1)) << 8;
    }

    private void write(int segment, int offset, boolean word, int value) {
        write(segment, offset, word, value, false);
    }

    private void write(int segment, int offset, boolean word, int value, boolean overlapT4) {
        int address = physical(segment, offset);
        boolean split = word && splitWord(address);
        dataTransfer(false, overlapT4 && !split);
        writeByte(address, value);
        if (word) {
            if (split) dataTransfer(true, overlapT4);
            writeByte(physical(segment, offset + 1), value >>> 8);
        }
    }

    private int readByte(int address) {
        int at = address & ADDRESS_MASK;
        int value = memory.read(at) & 0xff;
        if (debugger != null) debugger.access(at, value, false);
        return value;
    }

    private void writeByte(int address, int value) {
        int at = address & ADDRESS_MASK;
        memory.write(at, (byte) value);
        if (debugger != null) debugger.access(at, value & 0xff, true);
    }

    private boolean splitWord(int address) {
        return narrowBus || (address & 1) != 0;
    }

    private int input(int port, boolean word) {
        int waitStates = bus.ioWaitStates();
        dataTransfer(false, false, waitStates);
        int low = bus.readPort(port) & 0xff;
        if (!word) return low;
        if (splitWord(port)) dataTransfer(true, false, waitStates);
        return low | (bus.readPort((port + 1) & 0xffff) & 0xff) << 8;
    }

    private void output(int port, boolean word, int value) {
        boolean split = word && splitWord(port);
        int waitStates = bus.ioWaitStates();
        dataTransfer(false, !split, waitStates);
        bus.writePort(port, value & 0xff);
        if (word) {
            if (split) dataTransfer(true, true, waitStates);
            bus.writePort((port + 1) & 0xffff, (value >>> 8) & 0xff);
        }
    }

    private void push(int value) {
        push(value, false);
    }

    private void push(int value, boolean overlapT4) {
        general[SP] = (general[SP] - 2) & 0xffff;
        write(segments[SS], general[SP], true, value, overlapT4);
    }

    private void pushInstruction(int value) {
        if (narrowBus && lastByteStalled) {
            // After a stalled opcode the BIU has time for one sequential fetch before the write.
            work(2);
            prefetch.resume();
            work(1);
        }
        int stackClock = narrowBus && !lastByteStalled ? 8 : 7;
        waitForDataRequest(lastInstructionByte + stackClock);
        push(value, true);
        prefetch.resume();
    }

    private int pop() {
        int value = read(segments[SS], general[SP], true);
        general[SP] = (general[SP] + 2) & 0xffff;
        return value;
    }

    private int popInstruction() {
        waitForInputOrPop();
        int value = pop();
        prefetch.resume();
        return value;
    }

    private void waitForInputOrPop() {
        prefetch.suspend();
        work(narrowBus && lastByteStalled ? 4 : 3);
    }

    private void branch(int delta) { jump(segments[CS], (ip + delta) & 0xffff); }

    private void jump(int segment, int offset) {
        segments[CS] = segment;
        ip = offset;
        redirected = true;
        repeating = false;
    }

    private void interrupt(int vector) {
        // The vector is read before the stack writes, even when the stack overlaps it.
        int target = read(0, vector << 2, true);
        int segment = read(0, (vector << 2) + 2, true);
        int savedFlags = flags;
        flags &= ~(TF | IF);
        push(savedFlags);
        push(segments[CS]);
        push(ip);
        jump(segment, target);
        interrupted = true;
        trapPending = halted = false;
    }
}
