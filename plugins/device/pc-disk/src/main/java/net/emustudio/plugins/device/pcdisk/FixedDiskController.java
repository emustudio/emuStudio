/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.function.IntConsumer;

/** IBM 5160 Xebec fixed-disk adapter, DMA channel 3 / IRQ 5. */
final class FixedDiskController implements PcDiskContext, DmaContext.Completion {
    @Override
    public String getName() {
        return "IBM Xebec fixed-disk adapter";
    }

    static final int DRIVE_COUNT = 2;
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
    private final byte[] sectorBuffer = new byte[DiskDrive.SECTOR_BYTES];
    private int length, status, pattern, error, errorHead, errorChs, errorCylinder;
    private boolean pendingDma;
    private IntConsumer pendingCompletion;
    private DiskGeometry geometry;
    private long mediaGeneration;
    private int selectedDrive;
    private final DriveState[] drives;
    private byte[] optionRom = new byte[0];

    FixedDiskController(DiskDrive... disks) {
        if (disks.length != DRIVE_COUNT) throw new IllegalArgumentException("Expected two fixed disk drives");
        drives = Arrays.stream(disks).map(DriveState::new).toArray(DriveState[]::new);
    }

    void attach(DmaContext dma, PicContext pic, MemoryContext<Byte> memory, int irq, int dmaChannel) {
        this.irq = irq;
        this.dmaChannel = dmaChannel;
        this.dma = dma;
        this.pic = pic;
        this.memory = memory;
    }

    void setOptionRom(byte[] optionRom) {
        this.optionRom = optionRom;
    }

    @Override public byte[] optionRom() { return optionRom.clone(); }

    synchronized Status snapshot(int driveIndex) {
        DriveState drive = drives[driveIndex];
        return new Status(irq, dmaChannel, selectedDrive, drive.cylinder, drive.head, drive.sector, status, pattern, error,
                pendingDma, result.size());
    }

    static final class Status {
        final int irq, dmaChannel, selectedDrive, cylinder, head, sector, status, mask, sense, resultBytes;
        final boolean pendingDma, busy;

        private Status(int irq, int dmaChannel, int selectedDrive, int cylinder, int head, int sector,
                       int status, int mask, int sense, boolean pendingDma, int resultBytes) {
            this.irq = irq;
            this.dmaChannel = dmaChannel;
            this.selectedDrive = selectedDrive;
            this.cylinder = cylinder;
            this.head = head;
            this.sector = sector;
            this.status = status;
            this.mask = mask;
            this.sense = sense;
            this.pendingDma = pendingDma;
            this.resultBytes = resultBytes;
            busy = (status & BUSY) != 0;
        }
    }

    synchronized void reset() {
        dma.cancelTransfer(dmaChannel);
        pendingCompletion = null;
        length = status = pattern = error = errorHead = errorChs = errorCylinder = 0;
        selectedDrive = 0;
        for (DriveState drive : drives) drive.cylinder = drive.head = drive.sector = 0;
        pendingDma = false;
        result.clear();
        Arrays.fill(sectorBuffer, (byte) 0);
    }

    @Override public synchronized Integer readData(int port) {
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
            case 0x322:
                // The option ROM reads Drive 0 in bits 3–2 and Drive 1 in bits 1–0.
                return 0xf0 | (drives[0].disk.geometry().switchType() << 2) | drives[1].disk.geometry().switchType();
            default: return 0xff;
        }
    }

    @Override public synchronized void writeData(int port, Integer value) {
        switch (port) {
            case 0x320:
                if ((status & (COMMAND | INPUT)) != COMMAND) break;
                command[length++] = value;
                if (length == 6) status &= ~REQUEST;
                int expected = command[0] == 0x0c ? command.length : 6;
                if (length == expected) {
                    selectedDrive = (command[1] >>> 5) & 1;
                    DiskDrive disk = drives[selectedDrive].disk;
                    synchronized (disk) {
                        mediaGeneration = disk.generation();
                        geometry = disk.geometry();
                    }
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
                pendingCompletion = null;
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
        DriveState drive = drives[selectedDrive];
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
                    failure = driveCommand(op, drive);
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

    private int driveCommand(int op, DriveState drive) throws IOException {
        DiskDrive disk = drive.disk;
        drive.head = command[1] & 0x1f;
        drive.cylinder = ((command[2] & 0xc0) << 2) | command[3];
        drive.sector = command[2] & 0x3f;
        if (!disk.isMounted() || mediaGeneration != disk.generation()) return 4;
        if (drive.head >= geometry.heads() || drive.cylinder >= geometry.cylinders()
                || drive.sector >= geometry.sectorsPerTrack()) return 0x21;
        int address = (drive.cylinder * geometry.heads() + drive.head) * geometry.sectorsPerTrack() + drive.sector;
        int count = command[4] == 0 ? 256 : command[4];
        switch (op) {
            case 0: case 1: case 0x0b: case 0xe3: return 0;
            case 4: case 6: case 7:
                if (disk.isReadOnly()) return 3;
                int start = op == 4 ? 0 : address - address % geometry.sectorsPerTrack();
                int sectors = op == 4 ? geometry.sectors() : geometry.sectorsPerTrack();
                byte[] blank = new byte[sectors * DiskDrive.SECTOR_BYTES];
                Arrays.fill(blank, (byte) 0xf6);
                disk.write(mediaGeneration, start, blank, blank.length);
                return 0;
            case 5: case 8: case 0x0a:
                if (address + count > geometry.sectors()) return 0x14;
                if (op == 5) return 0;
                return transfer(disk, op == 0x0a, address, count);
            default: return 0x20;
        }
    }

    private int transfer(DiskDrive disk, boolean write, int address, int count) throws IOException {
        if (write && disk.isReadOnly()) return 3;
        byte[] buffer = new byte[count * DiskDrive.SECTOR_BYTES];
        long generation = mediaGeneration;
        if (!write) disk.read(generation, address, buffer);
        return requestDma(buffer, !write, bytes -> finishDiskTransfer(disk, generation, write, address, buffer, bytes));
    }

    private int requestDma(byte[] buffer, boolean toMemory, IntConsumer completion) {
        if ((pattern & DMA_ENABLE) == 0 || !dma.transfer(dmaChannel, memory, buffer, toMemory, this)) {
            return 0x20;
        }
        pendingCompletion = completion;
        status = BUSY;
        return TRANSFER_PENDING;
    }

    @Override public synchronized void transferCompleted(int bytes) {
        IntConsumer completion = pendingCompletion;
        pendingCompletion = null;
        if (completion != null) completion.accept(bytes);
    }

    private synchronized void finishBufferTransfer(int bytes) {
        finishCommand(bytes == sectorBuffer.length ? 0 : 0x20);
    }

    private synchronized void finishDiskTransfer(DiskDrive disk, long generation, boolean write, int address,
                                                 byte[] buffer, int bytes) {
        if (bytes != buffer.length || generation != disk.generation()) {
            finishCommand(0x20);
            return;
        }
        try {
            if (write) disk.write(generation, address, buffer, bytes);
            System.arraycopy(buffer, bytes - sectorBuffer.length, sectorBuffer, 0, sectorBuffer.length);
            finishCommand(0);
        } catch (IOException failure) {
            LOG.log(System.Logger.Level.ERROR, "Fixed disk image I/O failed", failure);
            finishCommand(3);
        }
    }

    private static final class DriveState {
        final DiskDrive disk;
        int cylinder, head, sector;

        DriveState(DiskDrive disk) {
            this.disk = disk;
        }
    }
}
