/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;

/**
 * PC/XT uPD765 controller for drives A: to D:.
 * The adapter ties the READY input high, so a command to an empty drive waits for index pulses until reset.
 */
final class FloppyController implements FloppyContext, DmaContext.Completion {
    private static final System.Logger LOG = System.getLogger(FloppyController.class.getName());
    // Command and parameter bytes, indexed by the low five bits of the command byte.
    private static final int[] COMMAND_SIZE = {0, 0, 9, 3, 2, 9, 9, 2, 1, 9, 2, 0, 9, 6, 0, 3,
            1, 9, 0, 0, 0, 0, 0, 0, 0, 9, 0, 0, 0, 9, 0, 0};
    private static final int ST0_ABNORMAL = 0x40, ST0_HEAD = 4;
    private static final int ST1_EN = 0x80, ST1_DE = 0x20, ST1_OR = 0x10, ST1_ND = 4, ST1_NW = 2, ST1_MA = 1;
    private static final int ST2_CM = 0x40, ST2_WC = 0x10;

    private final DriveState[] drives;
    private final int[] command = new int[9];
    private final Deque<Integer> result = new ArrayDeque<>();
    private final Deque<Integer> senses = new ArrayDeque<>();
    private final List<Step> steps = new ArrayList<>();
    private DmaContext dma;
    private PicContext pic;
    private MemoryContext<Byte> memory;
    private int irq, dmaChannel;
    private int control, length, operation, position, unit, head, stepBytes;
    private boolean nonDma, writing, dmaActive, stalled;
    private byte[] transfer;
    // Result bytes when the execution phase ends without terminal count.
    private int[] end;
    private DiskGeometry geometry;
    private long mediaGeneration;

    FloppyController(DiskDrive[] disks) {
        drives = Arrays.stream(disks).map(DriveState::new).toArray(DriveState[]::new);
    }

    @Override
    public String getName() {
        return "PC floppy controller";
    }

    void attach(DmaContext dma, PicContext pic, MemoryContext<Byte> memory, int irq, int dmaChannel) {
        this.dma = dma;
        this.pic = pic;
        this.memory = memory;
        this.irq = irq;
        this.dmaChannel = dmaChannel;
    }

    synchronized Status snapshot(int driveIndex) {
        DriveState drive = drives[driveIndex];
        return new Status(irq, dmaChannel, control, mainStatus(), operation, result.size(),
                drive.cylinder, drive.head, drive.sector);
    }

    synchronized void reset() {
        if (dmaActive) dma.cancelTransfer(dmaChannel);
        control = length = 0;
        for (DriveState drive : drives) drive.cylinder = drive.head = drive.sector = 0;
        nonDma = dmaActive = stalled = false;
        transfer = null;
        steps.clear();
        result.clear();
        senses.clear();
    }

    @Override
    public synchronized Integer readData(int port) {
        if (port == 0x3f4) return mainStatus();
        if (port != 0x3f5 || dmaActive) return 0xff;
        if (transfer != null && !writing) {
            int value = transfer[position++] & 0xff;
            pioByteDone();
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
        } else if (port == 0x3f5 && (control & 4) != 0 && result.isEmpty() && !dmaActive && !stalled) {
            if (transfer != null) {
                if (writing) {
                    transfer[position++] = value.byteValue();
                    pioByteDone();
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

    private int mainStatus() {
        if ((control & 4) == 0) return 0x80;
        if (!result.isEmpty()) return 0xd0;
        if (dmaActive || stalled) return 0x10;
        if (transfer != null) return writing ? 0xb0 : 0xf0;
        return length == 0 ? 0x80 : 0x90;
    }

    private void irq() {
        if ((control & 8) != 0) pic.raise(irq);
    }

    /**
     * In non-DMA mode the controller interrupts for every byte, and has no terminal count input.
     */
    private void pioByteDone() {
        if (position == transfer.length) complete(position, false);
        else irq();
    }

    private void execute() {
        unit = command[1] & 3;
        DriveState drive = drives[unit];
        DiskDrive disk = drive.disk;
        mediaGeneration = disk.generation();
        geometry = disk.geometry();
        head = (command[1] >>> 2) & 1;
        switch (operation) {
            case 3: // SPECIFY
                nonDma = (command[2] & 1) != 0;
                break;
            case 4: // SENSE DRIVE STATUS
                result.add((head << 2) | unit | 0x20 | (drive.cylinder == 0 ? 0x10 : 0)
                        | (disk.isMounted() ? (geometry.heads == 2 ? 8 : 0) | (disk.isReadOnly() ? 0x40 : 0) : 0));
                break;
            case 7: // RECALIBRATE
            case 15: // SEEK
                drive.cylinder = operation == 7 ? 0 : command[2];
                drive.head = head;
                drive.sector = 0;
                senses.addLast((drive.cylinder << 8) | 0x20 | (head << 2) | unit);
                irq();
                break;
            case 8: // SENSE INTERRUPT STATUS
                if (senses.isEmpty()) result.add(0x80);
                else {
                    int sense = senses.removeFirst();
                    result.add(sense & 0xff);
                    result.add(sense >>> 8);
                }
                break;
            case 2: // READ TRACK
            case 5: // WRITE DATA
            case 6: // READ DATA
            case 9: // WRITE DELETED DATA
            case 10: // READ ID
            case 12: // READ DELETED DATA
            case 13: // FORMAT TRACK
                startMediaCommand(drive);
                break;
            default: // Invalid; the original 765 also has no VERSION command.
                result.add(0x80);
                break;
        }
    }

    private void startMediaCommand(DriveState drive) {
        if (!drive.disk.isMounted()) {
            stalled = true; // No diskette, no index pulses: the ID search never ends.
            return;
        }
        drive.head = head;
        boolean write = operation == 5 || operation == 9 || operation == 13;
        if (write && drive.disk.isReadOnly()) {
            finish(failure(ST1_NW));
            return;
        }
        steps.clear();
        stepBytes = SECTOR_BYTES;
        switch (operation) {
            case 10:
                readId(drive);
                return;
            case 13:
                startFormat(drive);
                return;
            case 2:
                planReadTrack(drive);
                break;
            default:
                planData(drive);
                break;
        }
        if (steps.isEmpty()) {
            finish(end);
            return;
        }
        byte[] buffer = new byte[steps.size() * stepBytes];
        if (!write) {
            try {
                byte[] data = new byte[SECTOR_BYTES];
                for (int i = 0; i < steps.size(); i++) {
                    drive.disk.read(mediaGeneration, steps.get(i).imageSector, data);
                    System.arraycopy(data, 0, buffer, i * stepBytes, stepBytes);
                }
            } catch (IOException error) {
                failed(error);
                return;
            }
        }
        startTransfer(buffer, write);
    }

    /**
     * Plans READ DATA, WRITE DATA and their deleted-data variants. Each sector found gets the result that terminal
     * count during that sector produces; {@link #end} holds the result when the sequence ends by itself.
     */
    private void planData(DriveState drive) {
        boolean multiTrack = (command[0] & 0x80) != 0;
        boolean readDeleted = operation == 12;
        boolean skip = (command[0] & 0x20) != 0;
        int c = command[2], h = command[3], r = command[4], n = command[5], eot = command[6];
        int side = head, st0 = (head << 2) | unit, st2 = 0;
        while (true) {
            if (!trackInImage(drive.cylinder, side)) {
                end = status(st0 | ST0_ABNORMAL, ST1_MA | ST1_ND, st2, c, h, r, n);
                return;
            }
            if (c != drive.cylinder || h != side || r < 1 || r > geometry.sectorsPerTrack || n != 2) {
                end = status(st0 | ST0_ABNORMAL, ST1_ND, st2 | (c != drive.cylinder ? ST2_WC : 0), c, h, r, n);
                return;
            }
            int sector = r, sectorSide = side;
            if (readDeleted) {
                // A raw image stores only normal data address marks.
                st2 |= ST2_CM;
                if (!skip) {
                    end = status(st0, 0, st2, c, h, r, n);
                    steps.add(new Step(drive.cylinder, sectorSide, sector, end));
                    return;
                }
            }
            boolean last = false;
            int[] afterTerminalCount;
            if (r == eot) {
                if (multiTrack) {
                    h ^= 1;
                    r = 1;
                }
                if (!multiTrack || (h & 1) == 0) {
                    afterTerminalCount = status(st0, 0, st2, c + 1, h, 1, n);
                    end = status(st0 | ST0_ABNORMAL, ST1_EN, st2, c, h, r, n);
                    last = true;
                } else {
                    afterTerminalCount = status(st0, 0, st2, c, h, r, n);
                    side = 1;
                    st0 |= ST0_HEAD;
                }
            } else {
                r++;
                afterTerminalCount = status(st0, 0, st2, c, h, r, n);
            }
            if (!readDeleted) steps.add(new Step(drive.cylinder, sectorSide, sector, afterTerminalCount));
            if (last) return;
        }
    }

    /**
     * Plans READ TRACK: data fields in physical order from the index hole, around the track until EOT sectors.
     * The 8-bit sector count wraps, so EOT = 0 reads 256 sectors.
     */
    private void planReadTrack(DriveState drive) {
        int c = command[2], h = command[3], r = command[4], n = command[5], eot = command[6];
        int st0 = (head << 2) | unit;
        if (!trackInImage(drive.cylinder, head)) {
            end = status(st0 | ST0_ABNORMAL, ST1_MA | ST1_ND, 0, c, h, r, n);
            return;
        }
        int count = eot == 0 ? 256 : eot;
        stepBytes = n < 2 ? 128 << n : SECTOR_BYTES;
        int notFound = ST1_ND;
        for (int i = 0; i < count; i++) {
            int sector = i % geometry.sectorsPerTrack + 1;
            if (c == drive.cylinder && h == head && r == sector && n == 2) notFound = 0;
            steps.add(new Step(drive.cylinder, head, sector, status(st0, notFound, 0, c, h, r, n)));
        }
        end = status(st0 | ST0_ABNORMAL, notFound | ST1_EN, 0, c, h, r, n);
    }

    private void readId(DriveState drive) {
        int st0 = (head << 2) | unit;
        if (!trackInImage(drive.cylinder, head)) {
            finish(status(st0 | ST0_ABNORMAL, ST1_MA | ST1_ND, 0, drive.cylinder, head, 1, 2));
            return;
        }
        // The next ID field to pass under the head follows the last sector the drive accessed.
        drive.sector = drive.sector % geometry.sectorsPerTrack + 1;
        finish(status(st0, 0, 0, drive.cylinder, head, drive.sector, 2));
    }

    private void startFormat(DriveState drive) {
        int sectors = command[3];
        if (!trackInImage(drive.cylinder, head) || command[2] != 2 || sectors < 1
                || sectors > geometry.sectorsPerTrack) {
            finish(failure(ST1_ND));
            return;
        }
        startTransfer(new byte[sectors * 4], true);
    }

    private void startTransfer(byte[] buffer, boolean write) {
        transfer = buffer;
        writing = write;
        position = 0;
        if (nonDma) {
            irq();
            return;
        }
        dmaActive = (control & 8) != 0 && dma.transfer(dmaChannel, memory, transfer, !write, this);
        if (!dmaActive) finish(failure(ST1_OR));
    }

    @Override
    public synchronized void transferCompleted(int bytes, boolean terminalCount) {
        dmaActive = false;
        complete(bytes, terminalCount);
    }

    private void complete(int bytes, boolean terminalCount) {
        DiskDrive disk = drives[unit].disk;
        if (mediaGeneration != disk.generation()) {
            finish(failure(ST1_ND));
            return;
        }
        try {
            if (operation == 13) finish(bytes == transfer.length ? formatTrack(disk) : failure(ST1_OR));
            else finishData(disk, bytes, terminalCount);
        } catch (IOException failure) {
            failed(failure);
        }
    }

    private void finishData(DiskDrive disk, int bytes, boolean terminalCount) throws IOException {
        // Terminal count ends the command after the sector in progress.
        int done = terminalCount ? (bytes + stepBytes - 1) / stepBytes : steps.size();
        if (writing) {
            // The controller fills the rest of a sector cut short by terminal count with zeros.
            Arrays.fill(transfer, bytes, done * stepBytes, (byte) 0);
            // Each image write forces the image to storage, so write each run of adjacent image sectors at once.
            int first = 0;
            for (int i = 1; i <= done; i++) {
                if (i == done || steps.get(i).imageSector != steps.get(i - 1).imageSector + 1) {
                    byte[] data = Arrays.copyOfRange(transfer, first * stepBytes, i * stepBytes);
                    disk.write(mediaGeneration, steps.get(first).imageSector, data, data.length);
                    first = i;
                }
            }
        }
        Step last = steps.get(done - 1);
        DriveState drive = drives[unit];
        drive.head = last.head;
        drive.sector = last.sector;
        finish(terminalCount ? last.afterTerminalCount : end);
    }

    /**
     * Fills each sector named by the C/H/R/N IDs; fails with ND on the first ID the raw image cannot hold.
     * The chip increments R after each sector, so the result reports the last ID plus one.
     */
    private int[] formatTrack(DiskDrive disk) throws IOException {
        DriveState drive = drives[unit];
        byte[] fill = new byte[SECTOR_BYTES];
        Arrays.fill(fill, (byte) command[5]);
        for (int i = 0; i < transfer.length; i += 4) {
            int id = transfer[i + 2] & 0xff;
            if ((transfer[i] & 0xff) != drive.cylinder || (transfer[i + 1] & 0xff) != head
                    || id < 1 || id > geometry.sectorsPerTrack || transfer[i + 3] != 2) {
                return failure(ST1_ND);
            }
            disk.write(mediaGeneration, imageSector(drive.cylinder, head, id), fill, fill.length);
            drive.sector = id;
        }
        return status((head << 2) | unit, 0, 0, drive.cylinder, head, drive.sector + 1, command[2]);
    }

    private boolean trackInImage(int cylinder, int side) {
        return cylinder < DiskGeometry.CYLINDERS && side < geometry.heads;
    }

    private int imageSector(int cylinder, int side, int sector) {
        return (cylinder * geometry.heads + side) * geometry.sectorsPerTrack + sector - 1;
    }

    private static int[] status(int st0, int st1, int st2, int c, int h, int r, int n) {
        return new int[]{st0, st1, st2, c, h, r, n};
    }

    /**
     * Abnormal termination that reports the ID the command asked for.
     */
    private int[] failure(int st1) {
        int st0 = ST0_ABNORMAL | (head << 2) | unit;
        if (operation == 13) return status(st0, st1, 0, drives[unit].cylinder, head, 1, command[2]);
        return status(st0, st1, 0, command[2], command[3], command[4], command[5]);
    }

    private void failed(IOException failure) {
        LOG.log(System.Logger.Level.ERROR, "Floppy image I/O failed", failure);
        finish(failure(ST1_DE));
    }

    private void finish(int[] status) {
        transfer = null;
        for (int value : status) result.add(value & 0xff);
        irq();
    }

    /**
     * Consistent view of the registers and one drive's position.
     */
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

    private final class Step {
        final int head, sector, imageSector;
        final int[] afterTerminalCount;

        Step(int cylinder, int head, int sector, int[] afterTerminalCount) {
            this.head = head;
            this.sector = sector;
            this.afterTerminalCount = afterTerminalCount;
            imageSector = imageSector(cylinder, head, sector);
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
