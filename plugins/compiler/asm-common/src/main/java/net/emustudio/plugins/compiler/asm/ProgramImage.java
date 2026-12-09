/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.Compiler.OutputFormat;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;

public final class ProgramImage {
    private final IntelHEX physicalBytes = new IntelHEX();
    private final Map<Integer, Integer> displacedAddresses = new HashMap<>();
    private final BitSet relocations = new BitSet();
    private final OutputFormat format;
    private int firstReference = Integer.MAX_VALUE;
    private int lastReference = Integer.MIN_VALUE;

    public ProgramImage(OutputFormat format) {
        this.format = format;
    }

    public boolean isPrl() {
        return format == OutputFormat.PRL;
    }

    public void recordReferences(Relocation relocation) {
        firstReference = Math.min(firstReference, relocation.firstReference);
        lastReference = Math.max(lastReference, relocation.lastReference);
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
        relocations.clear(loadAddress, loadAddress + bytes.length);
        if (relocationOffset >= 0) {
            relocations.set(loadAddress + relocationOffset);
        }
        if (loadAddress != logicalAddress) {
            for (int i = 0; i < bytes.length; i++) {
                displacedAddresses.put(loadAddress + i, logicalAddress + i);
            }
        }
    }

    public NavigableMap<Integer, Byte> getCode() {
        return physicalBytes.getCode();
    }

    public int findProgramLocation() {
        return physicalBytes.findProgramLocation();
    }

    public void loadIntoMemory(MemoryContext<Byte> memory) {
        physicalBytes.loadIntoMemory(memory);
    }

    boolean addressesMatch() {
        return displacedAddresses.isEmpty();
    }

    boolean referencesMatch() {
        NavigableMap<Integer, Byte> code = getCode();
        return firstReference >= code.firstKey() && lastReference <= code.lastKey() + 1;
    }

    boolean relocates(int address) {
        return relocations.get(address);
    }

    void writeHex(Path output) throws IOException {
        physicalBytes.generate(output);
    }
}
