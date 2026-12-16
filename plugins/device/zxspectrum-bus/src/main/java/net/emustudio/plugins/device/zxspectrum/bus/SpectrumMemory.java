/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.intel8255a.Ppi8255A;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;

import static net.emustudio.plugins.device.intel8255a.Ppi8255A.*;
import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.Paging.*;

/**
 * Decodes the CPU and ULA addresses against ROM pages and physical byte memory.
 */
final class SpectrumMemory {
    static final int BANK_SIZE = 0x4000;
    private static final int[][] ALL_RAM_MAPS = {
            {0, 1, 2, 3}, {4, 5, 6, 7}, {4, 5, 6, 3}, {4, 7, 6, 3}
    };
    private final ModelProfile profile;
    private final MemoryContext<Byte> ram;
    private final byte[][] rom;
    private final Ppi8255A gama;
    // Low byte: 7FFD. High byte: 1FFD, or the Timex horizontal select register.
    private volatile int paging;

    SpectrumMemory(ModelProfile profile, MemoryContext<Byte> ram, byte[][] rom) {
        this.profile = profile;
        this.ram = ram;
        this.rom = rom;
        gama = profile.paging == GAMA ? new Ppi8255A() : null;
    }

    private static boolean isGamaPort(int port) {
        return (port & 0x9F) == 0x1F;
    }

    private static int gamaRegister(int port) {
        return (port >>> 5) & 3;
    }

    private static int physicalAddress(int bank, int address) {
        return bank * BANK_SIZE + (address & (BANK_SIZE - 1));
    }

    void reset() {
        paging = 0;
        if (gama != null) {
            gama.reset();
        }
    }

    boolean writePagingPort(int port, int value) {
        if (gama != null && isGamaPort(port)) {
            gama.write(gamaRegister(port), value);
            int previous = paging;
            paging = gama.outputPins(PORT_C) & 1;
            return previous != paging;
        }
        if (profile.paging == TIMEX && (port & 0xFF) == 0xF4) {
            paging = value << 8;
            return true;
        }
        if (isPagingLocked()) {
            return false;
        }
        if (profile.paging == AMSTRAD && (port & 0xF002) == 0x1000) {
            paging = (paging & 0xFF) | (value << 8);
            return true;
        }
        if (is128KPagingPort(port)) {
            paging = (paging & ~0xFF) | (value & 0x3F);
            return true;
        }
        return false;
    }

    boolean isPagingLocked() {
        return (paging & 0x20) != 0;
    }

    private boolean is128KPagingPort(int port) {
        switch (profile.paging) {
            case AMSTRAD:
                return (port & 0xC002) == 0x4000;
            case PENTAGON:
            case SPECTRUM_128:
                return (port & 0x8002) == 0;
            default:
                return false;
        }
    }

    int readPort(int port) {
        if (gama != null && isGamaPort(port)) {
            return gama.read(gamaRegister(port));
        }
        if (profile.paging == TIMEX && (port & 0xFF) == 0xF4) {
            return paging >>> 8;
        }
        if (profile.paging == AMSTRAD && (port & 0xF002) == 0) {
            return 0xFE; // Disconnected Centronics printer, BUSY low.
        }
        return -1;
    }

    void setParallelJoystick(int port, int pressed) {
        if (gama != null) {
            gama.setInputPins(port == 1 ? PORT_A : PORT_B, pressed < 0 ? 0xFF : pressed);
        }
    }

    boolean isBasicRomSelected() {
        return romPage(paging) == rom.length - 1;
    }

    boolean isContended(int address) {
        switch (profile.paging) {
            case AMSTRAD:
                return ramBank(address, paging) >= 4;
            case SPECTRUM_128:
                return address >= BANK_SIZE && (ramBank(address, paging) & 1) != 0;
            case TIMEX:
                return !isTimexExtension(address, paging) && profile.isContendedMemoryAddress(address);
            default:
                return profile.isContendedMemoryAddress(address);
        }
    }

    byte read(int address) {
        int state = paging;
        if (isTimexExtension(address, state)) {
            return (byte) profile.undrivenBusDataByte;
        }
        int bank = ramBank(address, state);
        if (bank < 0 && address < BANK_SIZE) {
            return rom[romPage(state)][address];
        }
        return bank < 0 ? (byte) profile.undrivenBusDataByte : ram.peek(physicalAddress(bank, address));
    }

    boolean write(int address, byte value) {
        int state = paging;
        int bank = ramBank(address, state);
        if (bank < 0 || isTimexExtension(address, state)) {
            return false;
        }
        ram.write(physicalAddress(bank, address), value);
        return true;
    }

    byte readScreen(int address) {
        int bank = profile.ramBanks == 8 ? ((paging & 8) == 0 ? 5 : 7) : 0;
        return ram.peek(physicalAddress(bank, address));
    }

    private int romPage(int state) {
        return (state >>> 4) & 1 | (state >>> 9) & 2;
    }

    private boolean isTimexExtension(int address, int state) {
        return profile.paging == TIMEX && (state & (0x100 << (address >>> 13))) != 0;
    }

    private int ramBank(int address, int paging) {
        int window = address >>> 14;
        if (profile.paging == AMSTRAD && (paging & 0x100) != 0) {
            return ALL_RAM_MAPS[(paging >>> 9) & 3][window];
        }
        if (profile.ramBanks == 8) {
            switch (window) {
                case 1:
                    return 5;
                case 2:
                    return 2;
                case 3:
                    return paging & 7;
                default:
                    return -1;
            }
        }
        if (gama != null && window >= 2) {
            return window - 1 + 2 * (paging & 1);
        }
        return window >= 1 && window <= profile.ramBanks ? window - 1 : -1;
    }
}
