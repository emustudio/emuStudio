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
package net.emustudio.application.recording;

import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.Immutable;

import java.util.List;
import java.util.Objects;

/**
 * What every page of a recording refers to: the computer and its registers.
 */
@Immutable
public final class RecordingHeader {
    private final String computerName;
    private final int addressBits;
    private final List<Register> registers;

    public RecordingHeader(String computerName, int addressBits, List<Register> registers) {
        if (addressBits < 1 || addressBits > 32) {
            throw new IllegalArgumentException("Number of address bits must be from 1 to 32, but it is " + addressBits);
        }
        this.computerName = Objects.requireNonNull(computerName);
        this.addressBits = addressBits;
        this.registers = List.copyOf(registers);
    }

    /**
     * @param addressSpaceSize number of addresses of the CPU
     * @return number of bits of the highest address; at least 1
     */
    public static int addressBits(int addressSpaceSize) {
        return Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, addressSpaceSize - 1)));
    }

    public String getComputerName() {
        return computerName;
    }

    public int getAddressBits() {
        return addressBits;
    }

    public List<Register> getRegisters() {
        return registers;
    }

    public String formatAddress(int address) {
        return Numbers.formatHex(address, addressBits);
    }

    public String formatRegister(int register, long value) {
        return Numbers.formatHex(value, registers.get(register).getBits());
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof RecordingHeader)) {
            return false;
        }
        RecordingHeader other = (RecordingHeader) o;
        return computerName.equals(other.computerName) && addressBits == other.addressBits
                && registers.equals(other.registers);
    }

    @Override
    public int hashCode() {
        return Objects.hash(computerName, addressBits, registers);
    }

    /**
     * Recorded number symbol, see {@link net.emustudio.emulib.application.debugging.Symbol}.
     */
    @Immutable
    public static final class Register {
        private final String name;
        private final int bits;

        public Register(String name, int bits) {
            if (bits < 1 || bits > 64) {
                throw new IllegalArgumentException("Number of bits must be from 1 to 64, but it is " + bits);
            }
            this.name = Objects.requireNonNull(name);
            this.bits = bits;
        }

        public String getName() {
            return name;
        }

        public int getBits() {
            return bits;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Register && ((Register) o).name.equals(name) && ((Register) o).bits == bits;
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, bits);
        }
    }
}
