/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * PC/XT uPD765 controller for drives A through D.
 */
final class FloppyController implements FloppyContext, DmaContext.Completion {
    @Override
    public String getName() {
        return "PC floppy controller";
    }

    private static final System.Logger LOG = System.getLogger(FloppyController.class.getName());
    private static final int[] COMMAND_SIZE = {0, 0, 9, 3, 2, 9, 9, 2, 1, 9, 2, 0, 9, 6, 0, 3,
            1, 9, 0, 0, 0, 0, 0, 0, 0, 9, 0, 0, 0, 9, 0, 0};
    private DmaContext dma;
    private int irq, dmaChannel;
    private PicContext pic;
    private MemoryContext<Byte> memory;
    private final int[] command = new int[9];
    private final Deque<Integer> result = new ArrayDeque<>();
    private final Deque<Integer> senses = new ArrayDeque<>();
    private int control, length, operation, position, unit, head, track, sector, size, firstSector;
    private boolean nonDma, writing, dmaActive;
    private byte[] transfer;
    private final DriveState[] drives;
    private DiskGeometry geometry;
    private long mediaGeneration;

    FloppyController(DiskDrive[] disks) {
        if (disks.length != DRIVE_COUNT) throw new IllegalArgumentException("Expected four diskette drives");
        drives = Arrays.stream(disks).map(DriveState::new).toArray(DriveState[]::new);
    }

    void attach(DmaContext dma, PicContext pic, MemoryContext<Byte> memory, int irq, int dmaChannel) {
        this.irq = irq;
        this.dmaChannel = dmaChannel;
        this.dma = dma;
        this.pic = pic;
        this.memory = memory;
    }

    synchronized Status snapshot(int driveIndex) {
        DriveState drive = drives[driveIndex];
        return new Status(irq, dmaChannel, control, mainStatus(), operation, result.size(),
                drive.cylinder, drive.head, drive.sector);
    }

    static final class Status {
        final int irq, dmaChannel, outputRegister, mainStatus, command, resultBytes, cylinder, head, sector;

        private Status(int irq, int dmaChannel, int outputRegister, int mainStatus, int command, int resultBytes,
                       int cylinder, int head, int sector) {
            this.irq = irq;
            this.dmaChannel = dmaChannel;
            this.outputRegister = outputRegister;
            this.mainStatus = mainStatus;
            this.command = command;
            this.resultBytes = resultBytes;
            this.cylinder = cylinder;
            this.head = head;
            this.sector = sector;
        }

        boolean motorOn(int driveIndex) {
            return (outputRegister & (0x10 << driveIndex)) != 0;
        }

        int driveSelect() {
            return outputRegister & 3;
        }
    }

    synchronized void reset() {
        if (dmaActive) dma.cancelTransfer(dmaChannel);
        control = length = 0;
        for (DriveState drive : drives) drive.cylinder = drive.head = drive.sector = 0;
        nonDma = dmaActive = false;
        transfer = null;
        result.clear();
        senses.clear();
    }

    private void irq() {
        if ((control & 8) != 0) pic.raise(irq);
    }

    private int mainStatus() {
        if ((control & 4) == 0) return 0x80;
        if (!result.isEmpty()) return 0xd0;
        if (dmaActive) return 0x10;
        if (transfer != null) return writing ? 0xb0 : 0xf0;
        return length == 0 ? 0x80 : 0x90;
    }

    @Override
    public synchronized Integer readData(int port) {
        if (port == 0x3f4) return mainStatus();
        if (port != 0x3f5 || dmaActive) return 0xff;
        if (transfer != null && !writing) {
            int value = transfer[position++] & 0xff;
            if (position == transfer.length) endTransfer(position);
            return value;
        }
        return result.isEmpty() ? 0xff : result.removeFirst();
    }

    @Override
    public synchronized void writeData(int port, Integer value) {
        if (port == 0x3f2) {
            boolean released = (control & 4) == 0 && (value & 4) != 0;
            if ((value & 4) == 0) reset();
            control = value;
            if (released) {
                for (int drive = 0; drive < drives.length; drive++) senses.addLast(0xc0 | drive);
                irq();
            }
        } else if (port == 0x3f5 && (control & 4) != 0 && result.isEmpty() && !dmaActive) {
            if (transfer != null) {
                if (writing) {
                    transfer[position++] = value.byteValue();
                    if (position == transfer.length) endTransfer(position);
                }
                return;
            }
            if (length == 0) operation = value & 31;
            command[length++] = value;
            if (length >= COMMAND_SIZE[operation]) {
                length = 0;
                execute();
            }
        }
    }

    private void execute() {
        unit = command[1] & 3;
        DriveState drive = drives[unit];
        DiskDrive disk = drive.disk;
        mediaGeneration = disk.generation();
        geometry = disk.geometry();
        head = (command[1] >>> 2) & 1;
        track = command[2];
        sector = command[4];
        size = command[5];
        switch (operation) {
            case 3:
                nonDma = (command[2] & 1) != 0;
                break; // SPECIFY
            case 4:
                result.add((head << 2) | unit | (drive.cylinder == 0 ? 0x10 : 0)
                        | (disk.isMounted() ? 0x20 | (geometry.heads() == 2 ? 8 : 0)
                        | (disk.isReadOnly() ? 0x40 : 0) : 0));
                break;
            case 7:
            case 15: // RECALIBRATE / SEEK
                drive.cylinder = operation == 7 ? 0 : track;
                drive.head = head;
                drive.sector = 0;
                senses.addLast((drive.cylinder << 8) | 0x20 | (head << 2) | unit);
                irq();
                break;
            case 8: { // SENSE INTERRUPT
                if (senses.isEmpty()) result.add(0x80);
                else {
                    int sense = senses.removeFirst();
                    result.add(sense & 0xff);
                    result.add(sense >>> 8);
                }
                break;
            }
            case 10: // READ ID
                track = drive.cylinder;
                sector = 1;
                size = 2;
                finish(disk.isMounted() && track < geometry.cylinders() && head < geometry.heads() ? 0 : 4);
                break;
            case 2:
            case 5:
            case 6:
            case 9:
            case 12:
                head = command[3];
                startTransfer(operation == 5 || operation == 9, false);
                break;
            case 13:
                track = drive.cylinder;
                sector = 1;
                size = command[2];
                startTransfer(true, true);
                break;
            case 16:
                result.add(0x80);
                break; // Original 765 has no VERSION command.
            default:
                result.add(0x80);
                break;
        }
    }

    private void startTransfer(boolean write, boolean format) {
        DriveState drive = drives[unit];
        DiskDrive disk = drive.disk;
        int sectorsPerTrack = geometry.sectorsPerTrack();
        if (!disk.isMounted() || track != drive.cylinder || track >= geometry.cylinders() || head >= geometry.heads()
                || sector < 1 || sector > sectorsPerTrack || size != 2) {
            finish(4);
            return;
        }
        if (write && disk.isReadOnly()) {
            finish(2);
            return;
        }
        int eot = Math.min(sectorsPerTrack, command[6]);
        int count = eot - sector + 1;
        if ((command[0] & 0x80) != 0 && head == 0 && geometry.heads() == 2) count += eot;
        if (format) count = command[3];
        if (count <= 0 || format && count > sectorsPerTrack) {
            finish(4);
            return;
        }
        firstSector = ((track * geometry.heads() + head) * sectorsPerTrack) + sector - 1;
        if (!format) count = Math.min(count, geometry.sectors() - firstSector);
        transfer = new byte[count * (format ? 4 : DiskDrive.SECTOR_BYTES)];
        writing = write;
        position = 0;
        if (!write) {
            try {
                disk.read(mediaGeneration, firstSector, transfer);
            } catch (IOException error) {
                failed(error);
                return;
            }
        }
        if (nonDma) return;
        dmaActive = (control & 8) != 0 && dma.transfer(dmaChannel, memory, transfer, !write, this);
        if (!dmaActive) finish(0x10);
    }

    @Override public void transferCompleted(int bytes) {
        endTransfer(bytes);
    }

    private synchronized void endTransfer(int bytes) {
        DiskDrive disk = drives[unit].disk;
        dmaActive = false;
        if (bytes == 0) {
            finish(0x10);
            return;
        }
        if (mediaGeneration != disk.generation()) {
            finish(4);
            return;
        }
        int error = 0;
        if (operation == 13) {
            if (bytes != transfer.length) error = 0x10;
            else {
                byte[] fill = new byte[DiskDrive.SECTOR_BYTES];
                Arrays.fill(fill, (byte) command[5]);
                try {
                    for (int i = 0; i < bytes; i += 4) {
                        int id = transfer[i + 2] & 0xff;
                        if ((transfer[i] & 0xff) != track || (transfer[i + 1] & 0xff) != head
                                || id < 1 || id > geometry.sectorsPerTrack() || transfer[i + 3] != 2) {
                            error = 4;
                            break;
                        }
                        disk.write(mediaGeneration, firstSector + id - 1, fill, fill.length);
                        sector = id;
                    }
                } catch (IOException failure) {
                    failed(failure);
                    return;
                }
            }
        } else {
            try {
                if (writing) disk.write(mediaGeneration, firstSector, transfer, bytes);
            } catch (IOException failure) {
                failed(failure);
                return;
            }
            int last = firstSector + (bytes - 1) / DiskDrive.SECTOR_BYTES;
            head = (last / geometry.sectorsPerTrack()) % geometry.heads();
            sector = last % geometry.sectorsPerTrack() + 1;
        }
        finish(error);
    }

    private void failed(IOException failure) {
        LOG.log(System.Logger.Level.ERROR, "Floppy image I/O failed", failure);
        finish(0x20);
    }

    private void finish(int error) {
        transfer = null;
        DriveState drive = drives[unit];
        drive.head = head;
        drive.sector = sector;
        int normal = error == 0 ? 0 : 0x40;
        if (!drive.disk.isMounted()) normal |= 8;
        result.addAll(Arrays.asList(normal | (head << 2) | unit, error, 0, track, head, sector, size));
        irq();
    }

    private static final class DriveState {
        final DiskDrive disk;
        int cylinder, head, sector;

        private DriveState(DiskDrive disk) {
            this.disk = disk;
        }
    }
}
