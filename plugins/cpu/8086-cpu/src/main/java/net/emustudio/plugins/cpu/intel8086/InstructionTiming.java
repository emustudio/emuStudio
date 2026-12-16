/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import static net.emustudio.plugins.cpu.intel8086.EmulatorTables.*;

/**
 * Decode clocks, effective-address deadlines, and the BIU state seen by the decoder.
 */
final class InstructionTiming {
    private final Instruction instruction;
    private final PrefetchQueue prefetch;
    private final boolean narrowBus;
    private final int twoClockDecodeMask;
    int firstByteClock, lastByteClock;
    boolean stalledOnOperandFetch, lastByteStalled, modRmFetchStalled, delayedDirectBranch, loopOpcodeStalled;
    boolean lastByteAtFetchEnd, wideDisplacementAtFetchEnd;
    int wideReadPrefetchMargin;
    private int modRmFetchClock, opcodeTiming;
    private boolean readingOpcode, previousByteAtFetchEnd, lastByteOpenedQueue;

    InstructionTiming(Instruction instruction, PrefetchQueue prefetch, boolean narrowBus) {
        this.instruction = instruction;
        this.prefetch = prefetch;
        this.narrowBus = narrowBus;
        twoClockDecodeMask = narrowBus ? TWO_CLOCK_DECODE : TWO_CLOCK_DECODE | SHORT_BRANCH;
    }

    int decodeByte(int index, int value, int clock, boolean stalled, boolean queueWasFull) {
        lastByteOpenedQueue = queueWasFull && !prefetch.isFull();
        previousByteAtFetchEnd = lastByteAtFetchEnd;
        lastByteAtFetchEnd = prefetch.isFinishingFetch();
        lastByteStalled = stalled;
        if (index == 0) {
            firstByteClock = clock;
            stalledOnOperandFetch = false;
            readingOpcode = true;
        } else {
            stalledOnOperandFetch |= stalled;
        }
        lastByteClock = clock;
        return readingOpcode ? opcodeDecodeClocks(value) : operandDecodeClocks(index - instruction.prefixes, value);
    }

    boolean usesCompletionBudget() {
        return (opcodeTiming & EXPLICIT_TIMING) == 0 && !hasTimedMemoryRead() && !hasTimedRegisterMultiplyOrDivide();
    }

    int completionBudget() {
        int opcode = instruction.opcode;
        int budget;
        if ((opcodeTiming & MULTIPLY_DIVIDE_GROUP) != 0) {
            budget = (opcode == 0xf6 ? UNARY_BYTE_CLOCKS : UNARY_WORD_CLOCKS)[instruction.reg];
        } else {
            budget = (instruction.mode == 3 ? REGISTER_CLOCKS : MEMORY_CLOCKS)[opcode];
        }
        int prefixClocks = 2 * instruction.prefixes;
        if (narrowBus && prefixClocks != 0 && (opcodeTiming & PREFIXED_WORD_ALU) != 0) prefixClocks++;
        return budget + prefixClocks;
    }

    int addressReadyClock() {
        if (instruction.mode != 0) return lastByteClock + (instruction.mode == 1 ? 6 : 5);
        if (instruction.rm == 6) return lastByteClock + 4;
        return modRmFetchClock + EFFECTIVE_CLOCKS[instruction.rm] + 1;
    }

    int narrowLoadClock() {
        int clock = memoryLoadBusClock();
        return (opcodeTiming & ALU_MEMORY_READ) == 0 ? clock : clock - 1;
    }

    boolean isShortBranch() {
        return (opcodeTiming & SHORT_BRANCH) != 0;
    }

    int farImmediateClock() {
        // A stall while draining a primed 8088 queue adds a decode clock on the far operand.
        return lastByteClock + (narrowBus && firstByteClock == 0 && stalledOnOperandFetch ? 1 : 0);
    }

    boolean hasTimedMemoryRead() {
        return instruction.mode != 3 && usesTimedMemoryRead();
    }

    private boolean usesTimedMemoryRead() {
        return (opcodeTiming & (MEMORY_READ_TIMING | MULTIPLY_DIVIDE_GROUP)) != 0;
    }

    boolean hasTimedRegisterMultiplyOrDivide() {
        return (opcodeTiming & MULTIPLY_DIVIDE_GROUP) != 0 && instruction.mode == 3
                && instruction.reg >= (narrowBus ? 5 : 4);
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
            return Math.max(addressClock, lastByteClock + afterDisplacement);
        }
        int afterDisplacement = mode == 2 ? 6 : rm == 1 || rm == 2 ? 7 : 8;
        return Math.max(addressClock + 4, lastByteClock + afterDisplacement);
    }

    int narrowStoreClock() {
        int mode = instruction.mode;
        int rm = instruction.rm;
        boolean delayed = modRmFetchStalled || instruction.prefixes != 0;
        boolean pairedAddress = rm == 1 || rm == 2;
        if (mode == 0) {
            if (rm == 6) return lastByteClock + (delayed ? 7 : 8);
            return modRmFetchClock + EFFECTIVE_CLOCKS[rm] + 4 + (pairedAddress && delayed ? 1 : 0);
        }
        int clock = lastByteClock + (mode == 1 ? 9 : 8);
        if (mode == 1 ? pairedAddress && delayed : pairedAddress || modRmFetchStalled) clock++;
        return clock;
    }

    boolean lateNarrowWordImmediate() {
        int mode = instruction.mode;
        return mode == 0 && instruction.rm == 6 || mode == 2 && modRmFetchStalled;
    }

    int narrowImmediateStoreClock(boolean word) {
        int mode = instruction.mode;
        int rm = instruction.rm;
        boolean prefixed = instruction.prefixes != 0;
        boolean cold = modRmFetchStalled;
        int clock = narrowStoreClock() + 2;
        if (!word) {
            if ((mode == 0 || mode == 1) && (rm == 0 || rm == 3) && !cold && !prefixed) clock++;
        } else if (mode == 0 && rm == 6) {
            clock += cold || prefixed ? 4 : 2;
        } else if (cold && (mode == 2 || rm >= 4) || mode == 2 && prefixed && rm >= 4) {
            clock += 2;
        }
        return clock;
    }

    int registerAluImmediateClocks(boolean wordImmediate) {
        if (!wordImmediate) return narrowBus && instruction.prefixes != 0 && !stalledOnOperandFetch ? 2 : 1;
        if (narrowBus) return 3 + prefetchedPrefixClocks();
        return prefetch.canStartFetch() ? 1 : 0;
    }

    int registerMoveImmediateClocks(boolean word) {
        if (narrowBus) return (word ? 3 : 1) + prefetchedPrefixClocks();
        return word && !lastByteAtFetchEnd ? 0 : 1;
    }

    int registerTestImmediateClocks(boolean word) {
        if (!word) return 1;
        return narrowBus ? 2 + 2 * prefetchedPrefixClocks() : 0;
    }

    private int prefetchedPrefixClocks() {
        return instruction.prefixes != 0 && !modRmFetchStalled ? 1 : 0;
    }

    int wideMoveImmediateClocks(boolean word) {
        if (!word) return 5;
        boolean wordFetchHandoff = previousByteAtFetchEnd && lastByteOpenedQueue
                && (instruction.mode != 2 || wideReadPrefetchMargin == 2);
        return wordFetchHandoff ? 5 : 4;
    }

    int wideMoveImmediatePrefetchMargin(boolean word, int clocks) {
        return instruction.mode == 2 || word && lastByteOpenedQueue ? clocks - 1 : 2;
    }

    private int opcodeDecodeClocks(int opcode) {
        readingOpcode = Instruction.isPrefix(opcode);
        if (readingOpcode) return 2;

        opcodeTiming = OPCODE_TIMING[opcode];
        if ((opcodeTiming & SUSPEND_ON_DECODE) != 0
                || (opcodeTiming & SUSPEND_ON_STALLED_8088_OPCODE) != 0 && narrowBus && lastByteStalled
                || (opcodeTiming & SUSPEND_ON_UNPREFIXED_QUEUED_OPCODE) != 0
                && !lastByteStalled && instruction.prefixes == 0) {
            prefetch.suspend();
        }
        if ((opcodeTiming & LOOP_TIMING) != 0) {
            loopOpcodeStalled = lastByteStalled;
            return 4;
        }
        return (opcodeTiming & twoClockDecodeMask) != 0 ? 2 : 1;
    }

    private int operandDecodeClocks(int index, int value) {
        if ((opcodeTiming & LOOP_TIMING) != 0) return 0;
        if (!narrowBus && isShortBranch()) {
            // A new sequential fetch starting with the displacement delays the redirect.
            delayedDirectBranch = prefetch.canStartFetch();
        }
        if ((opcodeTiming & DIRECT_TRANSFER) != 0) {
            if (index == (ENCODING[instruction.opcode] & 7)) {
                delayedDirectBranch = lastByteStalled || prefetch.fetchExtendsPastNextClock();
                prefetch.suspend();
            }
            return 1;
        }
        if (narrowBus && (instruction.opcode & 0xfc) == 0xa0 && index == 2) prefetch.suspendAfterQueueFill();

        boolean controlGroup = (opcodeTiming & CONTROL_GROUP) != 0;
        boolean indirectTransfer = controlGroup && instruction.reg >= 2 && instruction.reg <= 5;
        if (index == 1) {
            int extension = (value >>> 3) & 7;
            if ((opcodeTiming & MULTIPLY_DIVIDE_GROUP) != 0 && extension < 4) {
                opcodeTiming |= EXPLICIT_TIMING | ALU_MEMORY_READ;
            }
            modRmFetchClock = lastByteClock;
            modRmFetchStalled = lastByteStalled;
            if (value >= 0xc0) return controlGroup && (extension == 2 || extension == 3) ? 0 : 1;
            if (!usesTimedMemoryRead()) return 1;
            int rm = value & 7;
            int mode = value >>> 6;
            if (mode != 0) return DISPLACEMENT_DECODE_CLOCKS[rm];
            return rm == 6 ? 2 : 1;
        }
        if (!hasTimedMemoryRead()) return 1;
        if (narrowBus) {
            return instruction.mode == 0 && instruction.rm == 6 && instruction.prefixes != 0 && index == 2 ? 2 : 1;
        }

        if (instruction.mode == 1 && indirectTransfer && prefetch.isFinishingFetch()) {
            prefetch.suspend();
        } else if (instruction.mode == 2 && index == 2) {
            // A fetch finishing during the low byte shortens the window for another fetch.
            wideReadPrefetchMargin = prefetch.isFinishingFetch() ? 3 : 2;
        } else if (instruction.mode == 2 && index == 3) {
            wideDisplacementAtFetchEnd = instruction.rm >= 4 && prefetch.isFinishingFetch();
            if (wideDisplacementAtFetchEnd
                    || indirectTransfer && wideReadPrefetchMargin == 3 && !prefetch.isFetching()) {
                prefetch.suspend();
            }
        }
        return 1;
    }
}
