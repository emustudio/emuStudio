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
package net.emustudio.plugins.cpu.brainduck;

import net.jcip.annotations.Immutable;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the CPU knows about the program in memory, so that it can run it faster.
 * <p>
 * The profile describes addresses from 0 to {@link #end}. For each address, it knows the matching bracket, the loop level,
 * and an optimized operation which can replace instructions starting there:
 * <ul>
 *     <li>{@link #REPEAT}: the same instruction {@code + - < > .} repeated {@code n} times,</li>
 *     <li>{@link #COPY}: a loop like {@code [->+>++<<]}, which adds the current cell multiplied by factors to other cells, and
 *     clears it,</li>
 *     <li>{@link #SCAN}: a loop like {@code [<]} or {@code [>>]}, which moves the pointer until it finds a zero.</li>
 * </ul>
 * An optimized operation does not contain a breakpoint, except at its first address. Input is never optimized.
 */
@Immutable
final class Profile {
    static final byte NONE = 0;
    static final byte REPEAT = 1;
    static final byte COPY = 2;
    static final byte SCAN = 3;

    static final int NO_MATCH = -1;
    static final Profile EMPTY = build(new byte[0], new boolean[0]);

    /**
     * Address after the last profiled address
     */
    final int end;
    private final byte[] kinds;
    private final int[] counts;
    private final int[] jumps;
    private final int[] levels;
    private final Loop[] loops;

    private Profile(int end) {
        this.end = end;
        this.kinds = new byte[end];
        this.counts = new int[end];
        this.jumps = new int[end];
        this.levels = new int[end];
        this.loops = new Loop[end];
        Arrays.fill(jumps, NO_MATCH);
    }

    /**
     * Profiles a program.
     *
     * @param code        memory from address 0 to the end of the program
     * @param breakpoints breakpoints of the addresses of the code
     * @return profile
     */
    static Profile build(byte[] code, boolean[] breakpoints) {
        Profile profile = new Profile(code.length);
        profile.matchBrackets(code);
        profile.findRepeats(code, breakpoints);
        profile.findLoops(code, breakpoints);
        return profile;
    }

    /**
     * @param address address
     * @return optimized operation at the address, or {@link #NONE}
     */
    byte kind(int address) {
        return kinds[address];
    }

    /**
     * @param address address of a {@link #REPEAT} operation
     * @return how many times the instruction is repeated
     */
    int count(int address) {
        return counts[address];
    }

    /**
     * Returns where the CPU continues after a jump. For {@code [}, it is the address after the matching {@code ]}; for
     * {@code ]}, it is the address after the matching {@code [}.
     *
     * @param address address of a bracket
     * @return address, or {@link #NO_MATCH} if the bracket does not have a pair
     */
    int jump(int address) {
        return jumps[address];
    }

    /**
     * @param address address
     * @return number of loops around the instruction
     */
    int level(int address) {
        return levels[address];
    }

    /**
     * @param address address of a {@link #COPY} or {@link #SCAN} operation
     * @return the loop
     */
    Loop loop(int address) {
        return loops[address];
    }

    private void matchBrackets(byte[] code) {
        int[] open = new int[end];
        int level = 0;
        for (int address = 0; address < end; address++) {
            levels[address] = level;
            switch (code[address]) {
                case CpuImpl.HALT:
                    level = 0;      // loops do not cross the end of a program
                    break;
                case CpuImpl.LOOP_START:
                    open[level++] = address;
                    break;
                case CpuImpl.LOOP_END:
                    if (level > 0) {
                        int start = open[--level];
                        jumps[start] = address + 1;
                        jumps[address] = start + 1;
                        levels[address] = level;
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private void findRepeats(byte[] code, boolean[] breakpoints) {
        int following = 0;
        for (int address = end - 1; address >= 0; address--) {
            byte instruction = code[address];
            int next = address + 1;
            boolean repeated = isRepeatable(instruction) && next < end && code[next] == instruction && !breakpoints[next];
            following = repeated ? following + 1 : 1;
            if (following > 1) {
                kinds[address] = REPEAT;
                counts[address] = following;
            }
        }
    }

    private static boolean isRepeatable(byte instruction) {
        switch (instruction) {
            case CpuImpl.NEXT:
            case CpuImpl.PREVIOUS:
            case CpuImpl.INCREMENT:
            case CpuImpl.DECREMENT:
            case CpuImpl.PRINT:
                return true;
            default:
                return false;
        }
    }

    private void findLoops(byte[] code, boolean[] breakpoints) {
        for (int start = 0; start < end; start++) {
            if (code[start] == CpuImpl.LOOP_START && jumps[start] != NO_MATCH) {
                int last = jumps[start] - 1;
                Loop loop = analyzeLoop(code, breakpoints, start, last);
                if (loop != null) {
                    kinds[start] = loop.isScan() ? SCAN : COPY;
                    loops[start] = loop;
                }
            }
        }
    }

    private static Loop analyzeLoop(byte[] code, boolean[] breakpoints, int start, int last) {
        int offset = 0;
        int minOffset = 0;
        int maxOffset = 0;
        boolean onlyMoves = true;
        Map<Integer, Integer> changes = new TreeMap<>();
        for (int address = start + 1; address <= last; address++) {
            if (breakpoints[address]) {
                return null;
            }
            if (address == last) {
                break;
            }
            switch (code[address]) {
                case CpuImpl.NEXT:
                    offset++;
                    maxOffset = Math.max(maxOffset, offset);
                    break;
                case CpuImpl.PREVIOUS:
                    offset--;
                    minOffset = Math.min(minOffset, offset);
                    break;
                case CpuImpl.INCREMENT:
                    changes.merge(offset, 1, Integer::sum);
                    onlyMoves = false;
                    break;
                case CpuImpl.DECREMENT:
                    changes.merge(offset, -1, Integer::sum);
                    onlyMoves = false;
                    break;
                default:
                    return null;
            }
        }
        int bodyLength = last - start - 1;
        if (onlyMoves) {
            return (offset == 0) ? null : new Loop(offset, minOffset, maxOffset, bodyLength, new int[0], new int[0]);
        }
        Integer change = changes.remove(0);
        if (offset != 0 || change == null || (change & 0xFF) != 0xFF) {
            return null;     // the loop would not end after the current cell is decremented to 0
        }
        changes.values().removeIf(factor -> (factor & 0xFF) == 0);
        int[] offsets = new int[changes.size()];
        int[] factors = new int[changes.size()];
        int i = 0;
        for (Map.Entry<Integer, Integer> entry : changes.entrySet()) {
            offsets[i] = entry.getKey();
            factors[i] = entry.getValue();
            i++;
        }
        return new Loop(0, minOffset, maxOffset, bodyLength, offsets, factors);
    }

    /**
     * A loop which can be executed at once.
     */
    @Immutable
    static final class Loop {
        /**
         * How much a {@link #SCAN} loop moves the pointer in one iteration; 0 for a {@link #COPY} loop
         */
        final int step;
        /**
         * The lowest offset of the pointer in the loop body
         */
        final int minOffset;
        /**
         * The highest offset of the pointer in the loop body
         */
        final int maxOffset;
        /**
         * Number of instructions between the brackets
         */
        final int bodyLength;
        private final int[] offsets;
        private final int[] factors;

        Loop(int step, int minOffset, int maxOffset, int bodyLength, int[] offsets, int[] factors) {
            this.step = step;
            this.minOffset = minOffset;
            this.maxOffset = maxOffset;
            this.bodyLength = bodyLength;
            this.offsets = offsets;
            this.factors = factors;
        }

        boolean isScan() {
            return step != 0;
        }

        /**
         * @return number of cells which a {@link #COPY} loop changes, without the current one
         */
        int targets() {
            return offsets.length;
        }

        /**
         * @param target index of the target (0 - targets - 1)
         * @return offset of the target from the current cell
         */
        int offset(int target) {
            return offsets[target];
        }

        /**
         * @param target index of the target (0 - targets - 1)
         * @return how many times the current cell is added to the target
         */
        int factor(int target) {
            return factors[target];
        }

        /**
         * Returns the number of executed instructions.
         *
         * @param iterations how many times the body is executed
         * @return number of instructions, including the brackets
         */
        long cycles(long iterations) {
            return 1 + iterations * (bodyLength + 1);
        }
    }
}
