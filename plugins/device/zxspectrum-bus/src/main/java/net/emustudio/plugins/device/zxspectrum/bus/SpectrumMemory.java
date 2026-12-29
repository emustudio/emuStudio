/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.Paging;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.List;

/**
 * Memory map of a model: finds the ROM page or the RAM bank of each address.
 * <p>
 * RAM of models up to 48 kB is in the memory at the same addresses. Larger models have more RAM than the address space, so
 * they use two banks of the byte memory; bank n of the Spectrum is at n * 16 kB of them.
 */
@ThreadSafe
final class SpectrumMemory {
    static final int BANK_SIZE = 0x4000;
    static final int SIZE = 0x10000;
    private static final int MAX_SMALL_RAM_BANKS = 3;
    private static final byte UNDRIVEN = (byte) 0xFF;
    private static final int PAGING_LOCK = 0x20;
    private static final int[][] ALL_RAM_MAPS = {{0, 1, 2, 3}, {4, 5, 6, 7}, {4, 5, 6, 3}, {4, 7, 6, 3}};

    private final ModelProfile profile;
    private final MemoryContext<Byte> memory;
    private final byte[][] largeRam; // null if RAM has at most 48 kB
    private final List<byte[]> roms; // empty if ROM is in the memory
    private final GamaPorts gama = new GamaPorts();
    // Low byte: port 7FFDh, or the RAM page of Didaktik Gama. High byte: port 1FFDh, or F4h of Timex.
    private volatile int paging;

    /**
     * Creates the memory map.
     *
     * @param profile model
     * @param memory  memory with RAM
     * @param roms    ROM pages of 16 kB, or empty if ROM is in the memory; then the model must have one page
     * @throws PluginInitializationException if the model needs other ROM pages or more RAM
     */
    SpectrumMemory(ModelProfile profile, MemoryContext<Byte> memory, List<byte[]> roms)
            throws PluginInitializationException {
        if (roms.size() != profile.romPages && !(roms.isEmpty() && profile.romPages == 1)) {
            throw new PluginInitializationException(profile.displayName + " needs " + profile.romPages
                    + " ROM file(s) in setting " + DeviceImpl.ROMS + ", but there are " + roms.size());
        }
        this.profile = profile;
        this.memory = memory;
        this.roms = roms;
        this.largeRam = profile.ramBanks > MAX_SMALL_RAM_BANKS ? getLargeRam(profile, memory) : null;
    }

    private static byte[][] getLargeRam(ModelProfile profile, MemoryContext<Byte> memory)
            throws PluginInitializationException {
        if (memory instanceof ByteMemoryContext) {
            ByteMemoryContext byteMemory = (ByteMemoryContext) memory;
            if (byteMemory.getBanksCount() >= 2 && byteMemory.getCommonBoundary() == SIZE) {
                return new byte[][]{byteMemory.getRawBank(0), byteMemory.getRawBank(1)};
            }
        }
        throw new PluginInitializationException(profile.displayName
                + " needs the byte memory with settings banks = 2 and common_boundary = " + SIZE);
    }

    void reset() {
        gama.reset();
        paging = 0;
    }

    boolean isLarge() {
        return largeRam != null;
    }

    byte read(int address) {
        int state = paging;
        int ram = ramAddress(address, state);
        if (ram >= 0) {
            return readRam(ram);
        }
        if (address >= BANK_SIZE || isTimexExtension(address, state)) {
            return UNDRIVEN;
        }
        return roms.isEmpty() ? memory.peek(address) : roms.get(romPage(state))[address];
    }

    /**
     * Writes a value, if there is RAM at the address.
     *
     * @param address address
     * @param value   value
     * @return true if the caller has to notify memory listeners, because the memory does not
     */
    boolean write(int address, byte value) {
        int ram = ramAddress(address, paging);
        if (ram < 0) {
            return false;
        }
        if (largeRam == null) {
            memory.write(ram, value);
            return false;
        }
        largeRam[ram >>> 16][ram & 0xFFFF] = value;
        return true;
    }

    byte readScreen(int address) {
        if (profile.ramBanks == 8) {
            return readRam(((paging & 8) == 0 ? 5 : 7) * BANK_SIZE + (address & (BANK_SIZE - 1)));
        }
        return readRam(address);
    }

    /**
     * Reads the screen when the CPU refreshes the memory at the same time. The ULA uses the row of the CPU, and on models
     * with 128 kB also its bank.
     *
     * @param address        address from 0x4000 to 0x7FFF
     * @param refreshAddress registers I and R
     * @return value
     */
    byte readSnow(int address, int refreshAddress) {
        int snowAddress = address & (BANK_SIZE - 1) & ~0x7F | refreshAddress & 0x7F;
        int state = paging;
        int bank = 1;
        if (profile.ramBanks == 8) {
            bank = ramBank(refreshAddress, state) & 5 | ((state & 8) == 0 ? 0 : 2);
        }
        return readRam(bank * BANK_SIZE + snowAddress);
    }

    /**
     * Tells whether the ROM page with 48K BASIC is selected. It is always the last one.
     */
    boolean isBasicRomSelected() {
        return romPage(paging) == profile.romPages - 1;
    }

    boolean isPagingLocked() {
        return (paging & PAGING_LOCK) != 0;
    }

    boolean isContended(int address) {
        int state = paging;
        switch (profile.paging) {
            case AMSTRAD:
                return ramBank(address, state) >= 4;
            case SPECTRUM_128:
                return address >= BANK_SIZE && (ramBank(address, state) & 1) != 0;
            case PENTAGON:
                return false;
            default:
                return address >>> 14 == 1 && !isTimexExtension(address, state);
        }
    }

    /**
     * Reads a port which belongs to the paging hardware.
     *
     * @param port 16-bit port address
     * @return value, or -1 if it is another port
     */
    int readPort(int port) {
        if (profile.paging == Paging.GAMA && GamaPorts.isPort(port)) {
            return gama.read(port);
        }
        if (isTimexPort(port)) {
            return paging >>> 8;
        }
        if (profile.paging == Paging.AMSTRAD && (port & 0xF002) == 0) {
            return 0xFE; // no printer is connected
        }
        return -1;
    }

    /**
     * Writes a port. Nothing happens if it does not belong to the paging hardware.
     *
     * @param port  16-bit port address
     * @param value value
     * @return true if the memory map could change
     */
    boolean writePort(int port, int value) {
        int state = paging;
        if (profile.paging == Paging.GAMA && GamaPorts.isPort(port)) {
            gama.write(port, value);
            paging = gama.getRamPage();
        } else if (isTimexPort(port)) {
            paging = value << 8;
        } else if (isPagingLocked()) {
            return false;
        } else if (profile.paging == Paging.AMSTRAD && (port & 0xF002) == 0x1000) {
            paging = state & 0xFF | value << 8;
        } else if (is128Port(port)) {
            paging = state & 0xFF00 | value & 0x3F;
        }
        return paging != state;
    }

    void setGamaJoystick(int joystick, int directions) {
        gama.setJoystick(joystick, directions);
    }

    private boolean isTimexPort(int port) {
        return profile.paging == Paging.TIMEX && (port & 0xFF) == 0xF4;
    }

    private boolean is128Port(int port) {
        switch (profile.paging) {
            case AMSTRAD:
                return (port & 0xC002) == 0x4000;
            case SPECTRUM_128:
            case PENTAGON:
                return (port & 0x8002) == 0;
            default:
                return false;
        }
    }

    private int romPage(int state) {
        return ((state >>> 4) & 1 | (state >>> 9) & 2) & (profile.romPages - 1);
    }

    private byte readRam(int ram) {
        return largeRam == null ? memory.peek(ram) : largeRam[ram >>> 16][ram & 0xFFFF];
    }

    /**
     * Finds an address in RAM.
     *
     * @return address in the memory, or -1 if there is no RAM
     */
    private int ramAddress(int address, int state) {
        if (profile.ramBanks == 8) {
            int bank = ramBank(address, state);
            return bank < 0 ? -1 : bank * BANK_SIZE + (address & (BANK_SIZE - 1));
        }
        int window = address >>> 14;
        if (isTimexExtension(address, state)) {
            return -1;
        }
        if (largeRam != null) { // Didaktik Gama
            return window == 0 ? -1 : address + (window >= 2 ? (state & 1) * SIZE : 0);
        }
        // Without ROM files, the memory knows which addresses are ROM
        boolean ram = window == 0 ? roms.isEmpty() : window <= profile.ramBanks;
        return ram ? address : -1;
    }

    /**
     * Finds the RAM bank in a model with 128 kB.
     *
     * @return bank 0 - 7, or -1 if ROM is at the address
     */
    private int ramBank(int address, int state) {
        int window = address >>> 14;
        if (profile.paging == Paging.AMSTRAD && (state & 0x100) != 0) {
            return ALL_RAM_MAPS[(state >>> 9) & 3][window];
        }
        switch (window) {
            case 0:
                return -1;
            case 1:
                return 5;
            case 2:
                return 2;
            default:
                return state & 7;
        }
    }

    private boolean isTimexExtension(int address, int state) {
        return profile.paging == Paging.TIMEX && (state & (0x100 << (address >>> 13))) != 0;
    }
}
