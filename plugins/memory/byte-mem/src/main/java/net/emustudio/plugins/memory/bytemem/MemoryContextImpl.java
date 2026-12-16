/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class MemoryContextImpl extends AbstractMemoryContext<Byte> implements ByteMemoryContext {
    final static int DEFAULT_MEM_SIZE = 65536;
    private final RangeTree romRanges = new RangeTree();
    private volatile Byte[][] mem = new Byte[1][0];
    private int banksCount;
    private volatile int bankSelect = 0;
    private int bankCommon = 0;
    protected MemoryContextImpl() {
    }

    @Override
    public String getName() {
        return "Byte memory";
    }

    void init(int size, int banks, int bankCommon) {
        if (banks <= 0) {
            throw new IllegalArgumentException("Number of banks must be >= 1!");
        }

        this.bankCommon = bankCommon;
        this.banksCount = banks;
        mem = new Byte[banks][size];
        clear();
    }

    @Override
    public void clear() {
        for (Byte[] bank : mem) {
            Arrays.fill(bank, (byte) 0);
        }

        notifyMemoryContentChanged(-1);
    }

    public void clearWritable() {
        Byte[][] banks = mem;
        for (int address = 0; address < banks[0].length; address++) {
            if (isReadOnly(address)) continue;
            for (Byte[] bank : banks) bank[address] = 0;
        }
        notifyMemoryContentChanged(-1);
    }

    void destroy() {
        clear();
        mem = null;
        banksCount = 0;
    }

    @Override
    public int getBanksCount() {
        return banksCount;
    }

    @Override
    public int getSelectedBank() {
        return bankSelect;
    }

    @Override
    public void selectBank(int bankSelect) {
        if (bankSelect < banksCount) {
            this.bankSelect = bankSelect;
        }
    }

    @Override
    public int getCommonBoundary() {
        return bankCommon;
    }

    @Override
    public Byte read(int from) {
        int activeBank = (from < bankCommon) ? bankSelect : 0;
        return mem[activeBank][from];
    }

    public Byte readBank(int from, int bank) {
        if (from < bankCommon) {
            return mem[bank][from];
        } else {
            return mem[0][from];
        }
    }

    @Override
    public Byte[] read(int from, int count) {
        Byte[] memBank = mem[bank(from)];
        Objects.checkFromToIndex(from, from, memBank.length);
        int to = Math.min(memBank.length, from + count);
        return Arrays.copyOfRange(memBank, from, to);
    }

    @Override
    public void write(int to, Byte value) {
        if (!isReadOnly(to)) {
            mem[bank(to)][to] = value;

            notifyMemoryContentChanged(to);
        }
    }

    public void writeBank(int to, byte val, int bank) {
        if (!isReadOnly(to)) {
            int activeBank = (to < bankCommon) ? bank : 0;
            mem[activeBank][to] = val;

            notifyMemoryContentChanged(to);
        }
    }

    public void write(int to, Byte[] values, int count) {
        if (!romRanges.intersects(to, to + count - 1)) {
            System.arraycopy(values, 0, mem[bank(to)], to, count);

            notifyMemoryContentChanged(to, to + count - 1);
        }
    }

    /**
     * Loads writable cells across bank boundaries and reports one changed range.
     */
    public void writeImage(int to, byte[] values, int offset, int count) {
        Objects.checkFromIndexSize(to, count, getSize());
        Objects.checkFromIndexSize(offset, count, values.length);
        int first = -1;
        int last = -1;
        for (int i = 0; i < count; i++) {
            int address = to + i;
            if (isReadOnly(address)) continue;
            mem[bank(address)][address] = values[offset + i];
            if (first < 0) first = address;
            last = address;
        }
        if (first >= 0) notifyMemoryContentChanged(first, last);
    }

    @Override
    public Class<Byte> getCellTypeClass() {
        return Byte.class;
    }

    @Override
    public int getSize() {
        return mem[0].length;
    }

    @Override
    public void setReadWrite(AddressRange range) {
        if (range.getStartAddress() > range.getStopAddress()) {
            throw new IllegalArgumentException("Range stop address must be > than start address!");
        }
        removeROMRange(range);
    }

    @Override
    public boolean isReadOnly(int address) {
        return romRanges.isIn(address);
    }

    @Override
    public List<? extends AddressRange> getReadOnly() {
        return romRanges.getRanges();
    }

    @Override
    public void setReadOnly(AddressRange range) {
        if (range.getStartAddress() > range.getStopAddress()) {
            throw new IllegalArgumentException("Range stop address must be > than start address!");
        }
        addRomRange(range);
    }

    @Override
    public Byte[][] getRawMemory() {
        return mem;
    }

    private void removeROMRange(AddressRange rangeToRemove) {
        romRanges.remove(rangeToRemove.getStartAddress(), rangeToRemove.getStopAddress());
    }

    private void addRomRange(AddressRange range) {
        romRanges.add(range.getStartAddress(), range.getStopAddress());
    }

    private int bank(int address) {
        return (address < bankCommon) ? bankSelect : 0;
    }

}
