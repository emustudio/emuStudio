/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import java.util.Objects;

/**
 * Conventional RAM, display RAM, firmware at the top (U18/U19) and the option ROM at C8000h.
 * <p>
 * The CPU and the disks use it before the board is initialized. Then, and in all gaps, it reads as an open bus.
 */
final class XtMemory extends AbstractMemoryContext<Byte> {
    static final int SIZE = 1 << 20;
    static final int FIXED_ROM = 0xc8000;
    static final int MAX_RAM_KIB = 640;
    static final int RAM_BANK_KIB = 64;
    static final int RAM_STEP_KIB = 16; // the BIOS looks for RAM in blocks of this size
    private static final byte OPEN_BUS = (byte) 0xff;

    private final MemoryListener backingListener = this::notifyMemoryChanged;
    private MemoryContext<Byte> backing;
    private VideoContext video;
    private int ramEnd;
    private int videoStart, videoEnd;
    private byte[] firmware = new byte[0], fixedRom = new byte[0];

    void attach(MemoryContext<Byte> backing, int ramKiB, VideoContext video, byte[] firmware, byte[] fixedRom) {
        this.backing = Objects.requireNonNull(backing);
        this.video = video;
        this.videoStart = video.memoryAddress();
        this.videoEnd = videoStart + video.memorySize();
        this.fixedRom = fixedRom;
        backing.addMemoryListener(backingListener);
        configure(ramKiB, firmware);
    }

    /**
     * Changes the size of the conventional RAM and the BIOS.
     */
    void configure(int ramKiB, byte[] firmware) {
        this.ramEnd = ramKiB * 1024;
        this.firmware = firmware;
        notifyMemoryChanged(0, SIZE - 1);
    }

    /**
     * Stops listening to the backing memory. Its content can be still read.
     */
    void detach() {
        if (backing != null) backing.removeMemoryListener(backingListener);
    }

    byte[] firmware() {
        return firmware;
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
        if (!isVideo(address)) return isWritable(address) ? backing.read(address) : readRom(address);
        Byte value = backing.read(address);
        video.memoryAccessed(value & 0xff);
        return value;
    }

    @Override
    public Byte[] read(int address, int count) {
        Objects.checkFromIndexSize(address, count, SIZE);
        Byte[] data = new Byte[count];
        for (int i = 0; i < count; i++) data[i] = read(address + i);
        return data;
    }

    @Override
    public Byte peek(int address) {
        Objects.checkIndex(address, SIZE);
        return isWritable(address) ? backing.peek(address) : readRom(address);
    }

    @Override
    public void write(int address, Byte value) {
        Objects.checkIndex(address, SIZE);
        if (isWritable(address)) backing.write(address, value);
        if (isVideo(address)) video.memoryAccessed(value & 0xff);
    }

    @Override
    public void write(int address, Byte[] values) {
        Objects.checkFromIndexSize(address, values.length, SIZE);
        for (int i = 0; i < values.length; i++) write(address + i, values[i]);
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    private boolean isWritable(int address) {
        return address < ramEnd || isVideo(address);
    }

    boolean isVideo(int address) {
        return address >= videoStart && address < videoEnd;
    }

    private byte readRom(int address) {
        byte[] firmware = this.firmware; // another thread can change it
        int firmwareStart = SIZE - firmware.length;
        if (address >= firmwareStart) return firmware[address - firmwareStart];
        if (address >= FIXED_ROM && address < FIXED_ROM + fixedRom.length) return fixedRom[address - FIXED_ROM];
        return OPEN_BUS;
    }
}
