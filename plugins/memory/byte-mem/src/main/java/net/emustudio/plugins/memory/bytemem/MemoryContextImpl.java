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
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Cells of the byte memory.
 * <p>
 * Cells and the map of ROM are plain arrays without locks, because the CPU reads and writes them millions of times per
 * second. Other threads, such as the UI thread, can see them out of date while the CPU is running.
 */
@ThreadSafe
public class MemoryContextImpl extends AbstractMemoryContext<Byte> implements ByteMemoryContext {
    public static final int SIZE = 0x10000;
    public static final int MAX_BANKS = 256;

    private final int boundary;
    private final byte[][] banks;
    private final byte[] common;
    private final long[] rom = new long[SIZE / 64];

    private volatile byte[] selected;
    private volatile int selectedBank;

    /**
     * Creates the memory.
     *
     * @param banksCount     number of banks (1 - 256)
     * @param commonBoundary first address common to all banks (0 - 65536)
     * @throws IllegalArgumentException if a parameter is out of range
     */
    public MemoryContextImpl(int banksCount, int commonBoundary) {
        if (banksCount < 1 || banksCount > MAX_BANKS) {
            throw new IllegalArgumentException("Number of banks must be from 1 to " + MAX_BANKS + ", but it is " + banksCount);
        }
        if (commonBoundary < 0 || commonBoundary > SIZE) {
            throw new IllegalArgumentException("Common boundary must be from 0 to " + SIZE + ", but it is " + commonBoundary);
        }
        this.boundary = commonBoundary;
        this.banks = new byte[banksCount][];
        this.banks[0] = new byte[SIZE];
        for (int bank = 1; bank < banksCount; bank++) {
            this.banks[bank] = new byte[commonBoundary];
        }
        this.common = banks[0];
        this.selected = common;
    }

    @Override
    public Byte read(int address) {
        return (address < boundary) ? selected[address] : common[address];
    }

    @Override
    public Byte[] read(int address, int count) {
        checkRange(address, count);
        byte[] cells = selected;
        Byte[] result = new Byte[count];
        for (int i = 0; i < count; i++) {
            int a = address + i;
            result[i] = (a < boundary) ? cells[a] : common[a];
        }
        return result;
    }

    @Override
    public void write(int address, Byte value) {
        if ((rom[address >>> 6] & (1L << address)) != 0) {
            return;
        }
        if (address < boundary) {
            selected[address] = value;
        } else {
            common[address] = value;
        }
        notifyMemoryChanged(address, address);
    }

    @Override
    public void write(int address, Byte[] values) {
        checkRange(address, values.length);
        byte[] cells = selected;
        int changedFrom = -1;
        for (int i = 0; i < values.length; i++) {
            int a = address + i;
            if (isRom(a)) {
                if (changedFrom >= 0) {
                    notifyMemoryChanged(changedFrom, a - 1);
                    changedFrom = -1;
                }
                continue;
            }
            if (a < boundary) {
                cells[a] = values[i];
            } else {
                common[a] = values[i];
            }
            if (changedFrom < 0) {
                changedFrom = a;
            }
        }
        if (changedFrom >= 0) {
            notifyMemoryChanged(changedFrom, address + values.length - 1);
        }
    }

    @Override
    public Byte peek(int address) {
        return read(address);
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    @Override
    public int getSize() {
        return SIZE;
    }

    @Override
    public int getBanksCount() {
        return banks.length;
    }

    @Override
    public int getCommonBoundary() {
        return boundary;
    }

    @Override
    public int getSelectedBank() {
        return selectedBank;
    }

    @Override
    public void selectBank(int bank) {
        checkBank(bank);
        if (bank == selectedBank) {
            return;
        }
        selected = banks[bank];
        selectedBank = bank;
        if (boundary > 0) {
            notifyMemoryChanged(0, boundary - 1);
        }
    }

    @Override
    public byte peekBank(int bank, int address) {
        checkBank(bank);
        return (address < boundary) ? banks[bank][address] : common[address];
    }

    @Override
    public boolean isReadOnly(int address) {
        return isRom(address);
    }

    @Override
    public List<AddressRange> getReadOnlyRanges() {
        List<AddressRange> ranges = new ArrayList<>();
        int from = -1;
        for (int address = 0; address < SIZE; address++) {
            boolean readOnly = isRom(address);
            if (readOnly && from < 0) {
                from = address;
            } else if (!readOnly && from >= 0) {
                ranges.add(new AddressRange(from, address - 1));
                from = -1;
            }
        }
        if (from >= 0) {
            ranges.add(new AddressRange(from, SIZE - 1));
        }
        return ranges;
    }

    @Override
    public byte[] getRawBank(int bank) {
        checkBank(bank);
        return banks[bank];
    }

    @Override
    public void notifyRawChange(int from, int to) {
        if (from < 0 || to < from || to >= SIZE) {
            throw new IndexOutOfBoundsException("Range " + from + " - " + to + " is out of the memory");
        }
        notifyMemoryChanged(from, to);
    }

    /**
     * Writes a cell of a bank, as the CPU would if the bank was selected. ROM is not changed.
     *
     * @param bank    bank
     * @param address address
     * @param value   new value
     * @throws IndexOutOfBoundsException if the bank or the address does not exist
     */
    public void writeBank(int bank, int address, byte value) {
        checkBank(bank);
        if (isRom(address)) {
            return;
        }
        if (address < boundary) {
            banks[bank][address] = value;
        } else {
            common[address] = value;
        }
        notifyMemoryChanged(address, address);
    }

    /**
     * Writes cells of a bank, as the CPU would if the bank was selected, including ROM. Images define the content of ROM.
     *
     * @param bank    bank
     * @param address first address
     * @param values  new values
     * @throws IndexOutOfBoundsException if the bank or an address does not exist; nothing is written then
     */
    public void writeImage(int bank, int address, byte[] values) {
        checkBank(bank);
        checkRange(address, values.length);
        if (values.length == 0) {
            return;
        }
        int end = address + values.length;
        int bankedEnd = Math.max(address, Math.min(end, boundary));
        if (bankedEnd > address) {
            System.arraycopy(values, 0, banks[bank], address, bankedEnd - address);
        }
        if (end > bankedEnd) {
            System.arraycopy(values, bankedEnd - address, common, bankedEnd, end - bankedEnd);
        }
        notifyMemoryChanged(address, end - 1);
    }

    /**
     * Sets all cells except ROM to 0, in all banks.
     */
    public void clear() {
        for (byte[] cells : banks) {
            for (int address = 0; address < cells.length; address++) {
                if (!isRom(address)) {
                    cells[address] = 0;
                }
            }
        }
        notifyMemoryChanged(0, SIZE - 1);
    }

    /**
     * Makes addresses read-only or writable.
     *
     * @param range    addresses
     * @param readOnly true for ROM, false for RAM
     * @throws IndexOutOfBoundsException if the range is out of the memory
     */
    public synchronized void setReadOnly(AddressRange range, boolean readOnly) {
        if (range.getTo() >= SIZE) {
            throw new IndexOutOfBoundsException("Range " + range + " is out of the memory");
        }
        for (int address = range.getFrom(); address <= range.getTo(); address++) {
            if (readOnly) {
                rom[address >>> 6] |= 1L << address;
            } else {
                rom[address >>> 6] &= ~(1L << address);
            }
        }
    }

    private boolean isRom(int address) {
        return (rom[address >>> 6] & (1L << address)) != 0;
    }

    private void checkBank(int bank) {
        if (bank < 0 || bank >= banks.length) {
            throw new IndexOutOfBoundsException("Bank " + bank + " does not exist (0 - " + (banks.length - 1) + ")");
        }
    }

    private static void checkRange(int address, int count) {
        if (address < 0 || count < 0 || address > SIZE - count) {
            throw new IndexOutOfBoundsException("Addresses " + address + ".." + (address + count - 1)
                    + " are out of the memory (0 - " + (SIZE - 1) + ")");
        }
    }
}
