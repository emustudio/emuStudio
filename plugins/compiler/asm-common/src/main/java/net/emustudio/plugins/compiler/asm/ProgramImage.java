/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.NavigableMap;

public final class ProgramImage {
    private final IntelHEX physicalBytes = new IntelHEX();
    private boolean emittedDisplacedBytes;
    private final BitSet relocations = new BitSet();
    private final boolean prl;
    private int firstReference = Integer.MAX_VALUE;
    private int lastReference = Integer.MIN_VALUE;
    private int firstBranchTarget = Integer.MAX_VALUE;
    private int lastBranchTarget = Integer.MIN_VALUE;

    public ProgramImage(boolean prl) {
        this.prl = prl;
    }

    public boolean isPrl() {
        return prl;
    }

    public void recordReferences(Relocation relocation) {
        firstReference = Math.min(firstReference, relocation.firstReference);
        lastReference = Math.max(lastReference, relocation.lastReference);
    }

    public void recordBranchTarget(int target) {
        firstBranchTarget = Math.min(firstBranchTarget, target);
        lastBranchTarget = Math.max(lastBranchTarget, target);
    }

    public void requireInvariant(Relocation relocation, SourceCodePosition position, String operand) {
        if (isPrl()) {
            relocation.requireInvariant(position, operand);
            recordReferences(relocation);
        }
    }

    public void add(int loadAddress, int logicalAddress, byte... bytes) {
        add(loadAddress, logicalAddress, -1, bytes);
    }

    public void add(int loadAddress, int logicalAddress, int relocationOffset, byte... bytes) {
        physicalBytes.setNextAddress(loadAddress);
        physicalBytes.add(bytes);
        if (prl) {
            relocations.clear(loadAddress, loadAddress + bytes.length);
            if (relocationOffset >= 0) {
                relocations.set(loadAddress + relocationOffset);
            }
            emittedDisplacedBytes |= bytes.length > 0 && loadAddress != logicalAddress;
        }
    }

    public NavigableMap<Integer, Byte> getCode() {
        return physicalBytes.getCode();
    }

    public int findProgramLocation() {
        return physicalBytes.findProgramLocation();
    }

    int lengthFrom(int start) {
        NavigableMap<Integer, Byte> code = getCode();
        return code.isEmpty() ? 0 : Math.max(0, code.lastKey() + 1 - start);
    }

    void validateRange(int start, int length, boolean contiguous) {
        if (length < 0 || length > 0x10000 - start) {
            throw new IllegalArgumentException("SAVE range exceeds the physical address space");
        }
        if (contiguous && getCode().subMap(start, true, start + length, false).size() != length) {
            throw new IllegalArgumentException("SAVE TAP range has missing physical bytes");
        }
    }

    byte[] range(int start, int length) {
        byte[] bytes = new byte[length];
        getCode().subMap(start, true, start + length, false)
                .forEach((address, value) -> bytes[address - start] = value);
        return bytes;
    }

    public void loadIntoMemory(MemoryContext<Byte> memory) {
        physicalBytes.loadIntoMemory(memory);
    }

    boolean addressesMatch() {
        return !emittedDisplacedBytes;
    }

    boolean referencesMatch() {
        NavigableMap<Integer, Byte> code = getCode();
        return firstReference >= code.firstKey() && lastReference <= code.lastKey() + 1
                && firstBranchTarget >= code.firstKey() && lastBranchTarget <= code.lastKey();
    }

    boolean relocates(int address) {
        return relocations.get(address);
    }

    void writeHex(Path output) throws IOException {
        physicalBytes.generate(output);
    }
}
