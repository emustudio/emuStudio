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
package net.emustudio.plugins.memory.bytemem.api;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.List;

/**
 * Memory of 64 kB of bytes, with banks and read-only ranges (ROM).
 * <p>
 * Banks: addresses below the common boundary are banked, so the CPU sees there the cells of the selected bank. Addresses
 * from the common boundary up are common to all banks, and they are stored in bank 0. The memory has one bank, or the
 * common boundary is 0, if it is not banked.
 * <p>
 * ROM: read-only ranges are addresses, the same in all banks. A write to ROM through {@link MemoryContext} does nothing
 * and is not reported to listeners.
 * <p>
 * The selected bank is changed by {@link #selectBank(int)}, usually by a device on request of the CPU. Methods which only
 * read, such as {@link #peekBank(int, int)}, have no side effects.
 */
public interface ByteMemoryContext extends MemoryContext<Byte> {

    /**
     * Returns the number of addresses.
     *
     * @return 65536
     */
    int getSize();

    /**
     * Returns the number of banks.
     *
     * @return number of banks, at least 1
     */
    int getBanksCount();

    /**
     * Returns the first address which is common to all banks.
     *
     * @return common boundary (0 - 65536); addresses below it are banked
     */
    int getCommonBoundary();

    /**
     * Returns the bank which the CPU sees.
     *
     * @return selected bank (0 - banks count - 1)
     */
    int getSelectedBank();

    /**
     * Selects the bank which the CPU sees. If the bank changes, listeners are notified about all banked addresses.
     *
     * @param bank bank (0 - banks count - 1)
     * @throws IndexOutOfBoundsException if the bank does not exist
     */
    void selectBank(int bank);

    /**
     * Reads a cell as the CPU would see it if the bank was selected, without side effects.
     *
     * @param bank    bank (0 - banks count - 1)
     * @param address address
     * @return value of the cell
     * @throws IndexOutOfBoundsException if the bank or the address does not exist
     */
    byte peekBank(int bank, int address);

    /**
     * Tells whether an address is read-only.
     *
     * @param address address
     * @return true if the address is in ROM
     * @throws IndexOutOfBoundsException if the address does not exist
     */
    boolean isReadOnly(int address);

    /**
     * Returns the read-only ranges.
     *
     * @return disjoint ranges, sorted by address; adjacent ranges are joined
     */
    List<AddressRange> getReadOnlyRanges();

    /**
     * Returns the cells of a bank, for CPUs which need the fastest access, such as BrainDuck.
     * <p>
     * The array is the memory itself, not a copy. Bank 0 has 65536 cells and holds also the common addresses. Other banks
     * have only the banked addresses, so their length is the common boundary. A raw write ignores ROM and listeners are not
     * notified; call {@link #notifyRawChange(int, int)} afterwards.
     *
     * @param bank bank (0 - banks count - 1)
     * @return cells of the bank
     * @throws IndexOutOfBoundsException if the bank does not exist
     */
    byte[] getRawBank(int bank);

    /**
     * Notifies listeners about raw writes into the memory.
     *
     * @param from first changed address
     * @param to   last changed address (inclusive)
     * @throws IndexOutOfBoundsException if the range is out of the memory or empty
     */
    void notifyRawChange(int from, int to);
}
