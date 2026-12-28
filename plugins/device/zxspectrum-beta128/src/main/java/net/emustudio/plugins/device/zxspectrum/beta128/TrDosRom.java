/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.plugins.device.zxspectrum.bus.api.RomOverlay;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ROM with TR-DOS. It turns on when the CPU executes an instruction at 3D00h - 3DFFh with 48K BASIC selected, and off when it
 * executes an instruction in RAM.
 */
@ThreadSafe
class TrDosRom implements RomOverlay {
    private final byte[] bytes;
    private volatile boolean active;

    TrDosRom(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("TR-DOS ROM is missing: " + path);
        }
        if (Files.size(path) != SIZE) {
            throw new IOException("TR-DOS ROM must have " + SIZE + " bytes: " + path);
        }
        bytes = Files.readAllBytes(path);
        if (bytes.length != SIZE) {
            throw new IOException("TR-DOS ROM must have " + SIZE + " bytes: " + path);
        }
    }

    @Override
    public void opcodeFetch(int address, boolean basicRom) {
        if (address >= SIZE) {
            active = false;
        } else if (basicRom && (address & 0xFF00) == 0x3D00) {
            active = true;
        }
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public byte read(int address) {
        return bytes[address];
    }

    @Override
    public void reset() {
        active = false;
    }
}
