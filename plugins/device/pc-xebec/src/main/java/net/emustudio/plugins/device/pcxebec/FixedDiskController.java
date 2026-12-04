/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcxebec;

import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcxebec.api.FixedDiskContext;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.function.IntConsumer;

/** IBM 5160 Xebec fixed-disk adapter, DMA channel 3 / IRQ 5. */
final class FixedDiskController implements FixedDiskContext {
    private static final System.Logger LOG = System.getLogger(FixedDiskController.class.getName());
    private static final int REQUEST = 1, INPUT = 2, COMMAND = 4, BUSY = 8, IRQ = 0x20;
    private static final int DMA_ENABLE = 1, IRQ_ENABLE = 2;
    private static final int TRANSFER_PENDING = -1;
    private DmaContext dma;
    private int irq, dmaChannel;
    private PicContext pic;
    private MemoryContext<Byte> memory;
    private final Deque<Integer> result = new ArrayDeque<>();
    private final int[] command = new int[14];
    private final byte[] sectorBuffer = new byte[DiskContext.SECTOR_BYTES];
    private int length, status, pattern, error, errorHead, errorChs, errorCylinder;
    private boolean pendingDma;
    private DiskGeometry geometry;
    private long mediaGeneration;
    private int selectedDrive, cylinder, head, sector;
    private DiskContext disk;
    private byte[] optionRom = new byte[0];

    void attach(DmaContext dma, PicContext pic, MemoryContext<Byte> memory, int irq, int dmaChannel) {
        this.irq = irq;
        this.dmaChannel = dmaChannel;
        this.dma = dma;
        this.pic = pic;
        this.memory = memory;
    }

    void mount(DiskContext disk, byte[] optionRom) {
        this.disk = disk;
        this.optionRom = optionRom;
    }

    @Override public byte[] optionRom() { return optionRom.clone(); }

    synchronized String snapshot() {
        return String.format("IRQ %d    DMA channel %d%n%nDrive %d    Cylinder %d    Head %d    Sector %d%n"
                        + "Status %02Xh    Mask %02Xh    Sense %02Xh%nDMA %s    Result bytes %d%n%nMounted image%n%s",
                irq, dmaChannel, selectedDrive, cylinder, head, sector, status, pattern, error,
                pendingDma ? "Pending" : "Idle", result.size(), disk.isMounted() ? disk.mountedImage() : "Empty");
    }

    synchronized void reset() {
        dma.cancelTransfer(dmaChannel);
        length = status = pattern = error = errorHead = errorChs = errorCylinder = 0;
        pendingDma = false;
        result.clear();
        Arrays.fill(sectorBuffer, (byte) 0);
    }

    @Override public synchronized int read(int port) {
        switch (port) {
            case 0x320:
                status &= ~IRQ;
                if (result.isEmpty()) return 0;
                int value = result.removeFirst();
                if (result.isEmpty()) status = REQUEST;
                return value;
            case 0x321:
                int current = status;
                if ((status & INPUT) != 0 || length == 6 && command[0] == 0x0c) status |= REQUEST;
                return current;
            case 0x322: return 0xfc | DiskGeometry.find(false, disk.sectors()).orElseThrow().switchType();
            default: return 0xff;
        }
    }

    @Override public synchronized void write(int port, int value) {
        switch (port) {
            case 0x320:
                if ((status & (COMMAND | INPUT)) != COMMAND) break;
                command[length++] = value;
                if (length == 6) status &= ~REQUEST;
                int expected = command[0] == 0x0c ? command.length : 6;
                if (length == expected) {
                    mediaGeneration = disk.generation();
                    geometry = DiskGeometry.find(false, disk.sectors()).orElseThrow();
                    if ((pattern & DMA_ENABLE) != 0 && isDmaCommand(command[0]) && !dma.isEnabled(dmaChannel)) {
                        pendingDma = true;
                        status = BUSY;
                    } else {
                        execute();
                    }
                }
                break;
            case 0x321: reset(); break;
            case 0x322:
                dma.cancelTransfer(dmaChannel);
                result.clear();
                length = 0;
                pendingDma = false;
                status = REQUEST | COMMAND | BUSY;
                break;
            case 0x323: pattern = value; break;
            default: break;
        }
    }

    @Override public synchronized void advance() {
        if (pendingDma && dma.isEnabled(dmaChannel)) {
            pendingDma = false;
            execute();
        }
    }

    private static boolean isDmaCommand(int command) {
        return command == 8 || command == 0x0a || command == 0x0e || command == 0x0f;
    }

    private void execute() {
        int op = command[0];
        int drive = command[1] & 0x20;
        selectedDrive = drive >>> 5;
        head = command[1] & 0x1f;
        cylinder = ((command[2] & 0xc0) << 2) | command[3];
        sector = command[2] & 0x3f;
        int count = command[4] == 0 ? 256 : command[4];
        int address = (cylinder * geometry.heads() + head) * geometry.sectorsPerTrack() + sector;
        int failure = 0;
        try {
            switch (op) {
                case 3: // REQUEST SENSE
                    result.add(error);
                    result.add(errorHead);
                    result.add(errorChs);
                    result.add(errorCylinder);
                    error = 0;
                    break;
                case 0x0c: // INITIALIZE DRIVE CHARACTERISTICS
                case 0xe0: case 0xe4: // RAM and controller diagnostics
                    break;
                case 0x0d: result.add(0); break;
                case 0x0e: case 0x0f:
                    failure = requestDma(sectorBuffer, op == 0x0e, this::finishBufferTransfer);
                    break;
                default:
                    if (drive != 0 || !disk.isMounted() || mediaGeneration != disk.generation()) failure = 4;
                    else if (head >= geometry.heads() || cylinder >= geometry.cylinders() || sector >= geometry.sectorsPerTrack()) failure = 0x21;
                    else failure = driveCommand(op, address, count);
                    break;
            }
        } catch (IOException io) {
            LOG.log(System.Logger.Level.ERROR, "Fixed disk image I/O failed", io);
            failure = 3;
        }
        if (failure != TRANSFER_PENDING) finishCommand(failure);
    }

    private void finishCommand(int failure) {
        if (failure != 0) {
            error = failure | 0x80;
            errorHead = command[1];
            errorChs = command[2];
            errorCylinder = command[3];
        }
        result.add((command[1] & 0x20) | (failure == 0 ? 0 : 2));
        length = 0;
        status = INPUT | COMMAND | BUSY;
        if ((pattern & IRQ_ENABLE) != 0) {
            status |= IRQ;
            pic.raise(irq);
        }
    }

    private int driveCommand(int op, int address, int count) throws IOException {
        switch (op) {
            case 0: case 1: case 0x0b: case 0xe3: return 0;
            case 4: case 6: case 7:
                if (disk.isReadOnly()) return 3;
                int start = op == 4 ? 0 : address - address % geometry.sectorsPerTrack();
                int sectors = op == 4 ? geometry.sectors() : geometry.sectorsPerTrack();
                byte[] blank = new byte[sectors * DiskContext.SECTOR_BYTES];
                Arrays.fill(blank, (byte) 0xf6);
                disk.write(mediaGeneration, start, blank, blank.length);
                return 0;
            case 5: case 8: case 0x0a:
                if (address + count > geometry.sectors()) return 0x14;
                if (op == 5) return 0;
                return transfer(op == 0x0a, address, count);
            default: return 0x20;
        }
    }

    private int transfer(boolean write, int address, int count) throws IOException {
        if (write && disk.isReadOnly()) return 3;
        byte[] buffer = new byte[count * DiskContext.SECTOR_BYTES];
        if (!write) disk.read(mediaGeneration, address, buffer);
        return requestDma(buffer, !write, bytes -> finishDiskTransfer(write, address, buffer, bytes));
    }

    private int requestDma(byte[] buffer, boolean toMemory, IntConsumer completion) {
        if ((pattern & DMA_ENABLE) == 0 || !dma.transfer(dmaChannel, memory, buffer, toMemory, completion)) {
            return 0x20;
        }
        status = BUSY;
        return TRANSFER_PENDING;
    }

    private synchronized void finishBufferTransfer(int bytes) {
        finishCommand(bytes == sectorBuffer.length ? 0 : 0x20);
    }

    private synchronized void finishDiskTransfer(boolean write, int address, byte[] buffer, int bytes) {
        if (bytes != buffer.length || mediaGeneration != disk.generation()) {
            finishCommand(0x20);
            return;
        }
        try {
            if (write) disk.write(mediaGeneration, address, buffer, bytes);
            System.arraycopy(buffer, bytes - sectorBuffer.length, sectorBuffer, 0, sectorBuffer.length);
            finishCommand(0);
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.ERROR, "Fixed disk image I/O failed", failure);
            finishCommand(3);
        }
    }
}
