/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.List;

/**
 * Cells of the byte memory.
 * <p>
 * Cells and the map of ROM are plain arrays without locks, because the CPU reads and writes them millions of times per
 * second. Other threads, such as the UI thread, can see them out of date while the CPU is running.
 */
@ThreadSafe
public class MemoryContextImpl extends AbstractMemoryContext<Byte> implements ByteMemoryContext {
    public static final int DEFAULT_SIZE = 0x10000;
    public static final int MAX_SIZE = 0x1000000;
    public static final int MAX_BANKS = 256;

    private final int size;
    private final int boundary;
    private final byte[][] banks;
    private final byte[] common;
    private final long[] rom;

    private volatile byte[] selected;
    private volatile int selectedBank;

    /**
     * Creates a memory of 64 kB.
     *
     * @param banksCount     number of banks (1 - 256)
     * @param commonBoundary first address common to all banks (0 - 65536)
     * @throws IllegalArgumentException if a parameter is out of range
     */
    public MemoryContextImpl(int banksCount, int commonBoundary) {
        this(DEFAULT_SIZE, banksCount, commonBoundary);
    }

    /**
     * Creates the memory.
     *
     * @param size           number of addresses (1 - 16777216)
     * @param banksCount     number of banks (1 - 256)
     * @param commonBoundary first address common to all banks (0 - size)
     * @throws IllegalArgumentException if a parameter is out of range
     */
    public MemoryContextImpl(int size, int banksCount, int commonBoundary) {
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("Size must be from 1 to " + MAX_SIZE + ", but it is " + size);
        }
        if (banksCount < 1 || banksCount > MAX_BANKS) {
            throw new IllegalArgumentException("Number of banks must be from 1 to " + MAX_BANKS + ", but it is " + banksCount);
        }
        if (commonBoundary < 0 || commonBoundary > size) {
            throw new IllegalArgumentException("Common boundary must be from 0 to the size of the memory ("
                    + Numbers.formatHex(size, 32) + "), but it is " + Numbers.formatHex(commonBoundary, 32));
        }
        this.size = size;
        this.rom = new long[(size + 63) / 64];
        this.boundary = commonBoundary;
        this.banks = new byte[banksCount][];
        this.banks[0] = new byte[size];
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
        if (isRom(address)) {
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
        return size;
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
        for (int address = 0; address < size; address++) {
            boolean readOnly = isRom(address);
            if (readOnly && from < 0) {
                from = address;
            } else if (!readOnly && from >= 0) {
                ranges.add(new AddressRange(from, address - 1));
                from = -1;
            }
        }
        if (from >= 0) {
            ranges.add(new AddressRange(from, size - 1));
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
        if (from < 0 || to < from || to >= size) {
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
        notifyMemoryChanged(0, size - 1);
    }

    /**
     * Makes addresses read-only or writable.
     *
     * @param range    addresses
     * @param readOnly true for ROM, false for RAM
     * @throws IndexOutOfBoundsException if the range is out of the memory
     */
    public synchronized void setReadOnly(AddressRange range, boolean readOnly) {
        if (range.getTo() >= size) {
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

    /**
     * @return number of bits of an address: at least 16, or 20 if the memory is larger than 64 kB, because the CPU can use
     * more addresses than the memory has
     */
    public int getAddressBits() {
        return Math.max((size > DEFAULT_SIZE) ? 20 : 16, 32 - Integer.numberOfLeadingZeros(size - 1));
    }

    /**
     * Formats an address as a hexadecimal number.
     *
     * @param address address
     * @return for example {@code 0x0100}; all addresses of the memory have the same length
     */
    public String formatAddress(int address) {
        return Numbers.formatHex(address, getAddressBits());
    }

    private boolean isRom(int address) {
        return (rom[address >>> 6] & (1L << address)) != 0;
    }

    private void checkBank(int bank) {
        if (bank < 0 || bank >= banks.length) {
            throw new IndexOutOfBoundsException("Bank " + bank + " does not exist (0 - " + (banks.length - 1) + ")");
        }
    }

    private void checkRange(int address, int count) {
        if (address < 0 || count < 0 || address > size - count) {
            throw new IndexOutOfBoundsException("Addresses " + address + ".." + (address + count - 1)
                    + " are out of the memory (0 - " + (size - 1) + ")");
        }
    }
}
