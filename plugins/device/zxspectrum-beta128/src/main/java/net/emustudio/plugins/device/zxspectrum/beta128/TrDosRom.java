/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.plugins.device.zxspectrum.bus.api.SpectrumRomOverlay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class TrDosRom implements SpectrumRomOverlay {
    private static final int BANK_SIZE = 0x4000;
    private final byte[] bytes;
    private volatile boolean active;

    TrDosRom(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("TR-DOS ROM is missing: " + path);
        }
        if (Files.size(path) != BANK_SIZE) {
            throw new IOException("TR-DOS ROM must be 16 KiB: " + path);
        }
        bytes = Files.readAllBytes(path);
        if (bytes.length != BANK_SIZE) {
            throw new IOException("TR-DOS ROM must be 16 KiB: " + path);
        }
    }

    @Override
    public String getName() {
        return "TR-DOS ROM";
    }

    @Override
    public void opcodeFetch(int address, boolean basicRomSelected) {
        if (address >= BANK_SIZE) {
            active = false;
        } else if (basicRomSelected && (address & 0xFF00) == 0x3D00) {
            active = true;
        }
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public byte readRom(int address) {
        return bytes[address];
    }

    @Override
    public void reset() {
        active = false;
    }
}
