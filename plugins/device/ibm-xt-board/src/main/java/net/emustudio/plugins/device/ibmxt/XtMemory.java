/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import java.util.Objects;

/**
 * Conventional RAM plus display RAM, U18/U19 and the C8000 option ROM.
 */
final class XtMemory implements MemoryContext<Byte> {
    static final int SIZE = 1 << 20;
    static final int FIXED_ROM = 0xc8000;
    static final int DEFAULT_RAM_KIB = 640;
    static final int RAM_BANK_KIB = 64;
    private volatile int ramEnd = DEFAULT_RAM_KIB * 1024;
    private MemoryContext<Byte> backing;
    private int videoStart, videoSize;
    private byte[] firmware = new byte[0], fixedRom = new byte[0];

    @Override
    public String getName() {
        return "IBM PC/XT memory";
    }

    void attach(MemoryContext<Byte> backing, VideoContext video, byte[] firmware, byte[] fixedRom) {
        this.backing = backing;
        videoStart = video.memoryAddress();
        videoSize = video.memorySize();
        this.firmware = firmware;
        this.fixedRom = fixedRom;
    }

    void setFirmware(byte[] image) {
        firmware = image;
    }

    void setConventionalRamKiB(int ramKiB) {
        ramEnd = ramKiB * 1024;
    }

    int conventionalRamKiB() {
        return ramEnd / 1024;
    }

    /**
     * The fixed disk adapter is installed when it supplies an option ROM.
     */
    boolean hasOptionRom() {
        return fixedRom.length != 0;
    }

    @Override
    public Byte read(int address) {
        Objects.checkIndex(address, SIZE);
        if (address < ramEnd) return backing.read(address);
        if (address >= videoStart && address < videoStart + videoSize) return backing.read(address);
        if (address >= SIZE - firmware.length) return firmware[address - (SIZE - firmware.length)];
        if (address >= FIXED_ROM && address < FIXED_ROM + fixedRom.length) return fixedRom[address - FIXED_ROM];
        return (byte) 0xff;
    }

    @Override
    public Byte[] read(int address, int count) {
        Objects.checkFromIndexSize(address, 0, SIZE);
        Byte[] data = new Byte[Math.min(count, SIZE - address)];
        for (int i = 0; i < data.length; i++) data[i] = read(address + i);
        return data;
    }

    @Override
    public void write(int address, Byte value) {
        Objects.checkIndex(address, SIZE);
        if (address < ramEnd || address >= videoStart && address < videoStart + videoSize)
            backing.write(address, value);
    }

    @Override
    public void write(int address, Byte[] values, int count) {
        Objects.checkFromIndexSize(address, count, SIZE);
        Objects.checkFromIndexSize(0, count, values.length);
        for (int i = 0; i < count; i++) write(address + i, values[i]);
    }

    @Override
    public void clear() {
        backing.clear();
    }

    @Override
    public Class<Byte> getCellTypeClass() {
        return Byte.class;
    }

    @Override
    public int getSize() {
        return SIZE;
    }

    @Override
    public void addMemoryListener(MemoryListener listener) {
        backing.addMemoryListener(listener);
    }

    @Override
    public void removeMemoryListener(MemoryListener listener) {
        backing.removeMemoryListener(listener);
    }

    @Override
    public void setMemoryNotificationsEnabled(boolean enabled) {
        backing.setMemoryNotificationsEnabled(enabled);
    }

    @Override
    public boolean areMemoryNotificationsEnabled() {
        return backing.areMemoryNotificationsEnabled();
    }
}
