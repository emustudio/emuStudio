/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Disk controller uPD765A with the built-in drive of ZX Spectrum +3. The computer does not connect its interrupt and DMA, so
 * programs poll the status. Reading does not take time: data are ready at once.
 */
@ThreadSafe
public class FloppyController implements PortDevice {
    private static final int CYCLE_READY = 0x80;
    private static final int CONTROLLER_TO_CPU = 0x40;
    private static final int EXECUTION = 0x20;
    private static final int BUSY = 0x10;
    private static final int ABNORMAL = 0x40;
    private static final int NO_DATA = 0x04;
    private static final int WRITE_PROTECTED = 0x02;
    private static final int END_OF_CYLINDER = 0x80;
    private static final int DELETED_MARK = 0x40;
    private static final int[] COMMAND_LENGTH = {1, 1, 9, 3, 2, 9, 9, 2, 1, 9, 2, 1, 9, 6, 1, 3,
            1, 9, 1, 1, 1, 1, 1, 1, 1, 9, 1, 1, 1, 9, 1, 1};

    @GuardedBy("this")
    private final int[] command = new int[9];
    @GuardedBy("this")
    private final Deque<Integer> result = new ArrayDeque<>();
    private final BooleanSupplier pagingLocked;
    @GuardedBy("this")
    private int commandBytes;
    private volatile DskImage image;
    private volatile boolean motor;
    private volatile int cylinder;
    @GuardedBy("this")
    private int head;
    @GuardedBy("this")
    private int nextId;
    @GuardedBy("this")
    private int seekStatus = -1;
    @GuardedBy("this")
    private byte[] transfer;
    @GuardedBy("this")
    private int position;
    private volatile Runnable changeListener = () -> {
    };

    FloppyController(BooleanSupplier pagingLocked) {
        this.pagingLocked = pagingLocked;
    }

    /**
     * Tells whether the controller can answer at a port. The computer uses only the bit 1 of the low byte.
     *
     * @param port low byte of the port address
     * @return true if it can, for some high bytes
     */
    static boolean isLowByteDecoded(int port) {
        return (port & 2) == 0;
    }

    private static int decodedPort(int port) {
        return port & 0xF002;
    }

    private static DskImage.Sector sectorAt(List<DskImage.Sector> sectors, int index) {
        return index < sectors.size() ? sectors.get(index) : null;
    }

    @Override
    public boolean canRead(int port) {
        int decoded = decodedPort(port);
        return decoded == 0x2000 || decoded == 0x3000;
    }

    @Override
    public boolean canWrite(int port) {
        int decoded = decodedPort(port);
        return decoded == 0x3000 || (decoded == 0x1000 && !pagingLocked.getAsBoolean());
    }

    @Override
    public synchronized Byte read(int port) {
        return (byte) readRegister(port);
    }

    private int readRegister(int port) {
        int decoded = decodedPort(port);
        if (decoded == 0x2000) {
            int seek = seekStatus < 0 ? 0 : 1 << (seekStatus & 3);
            int status = CYCLE_READY | seek;
            if (transfer != null) {
                return status | CONTROLLER_TO_CPU | EXECUTION | BUSY;
            }
            if (!result.isEmpty()) {
                return status | CONTROLLER_TO_CPU | BUSY;
            }
            return commandBytes == 0 ? status : status | BUSY;
        }
        if (decoded != 0x3000) {
            return 0xFF;
        }
        if (transfer != null) {
            int data = transfer[position++] & 0xFF;
            if (position == transfer.length) {
                transfer = null;
            }
            return data;
        }
        return result.isEmpty() ? 0xFF : result.removeFirst();
    }

    @Override
    public void write(int port, Byte data) {
        boolean oldMotor = motor;
        int oldCylinder = cylinder;
        writeRegister(port, data);
        if (motor != oldMotor || cylinder != oldCylinder) {
            changeListener.run();
        }
    }

    private synchronized void writeRegister(int port, byte data) {
        int decoded = decodedPort(port);
        if (decoded == 0x1000) {
            motor = (data & 0x08) != 0;
            if (!motor) {
                abortRead();
            }
        } else if (decoded == 0x3000 && transfer == null && result.isEmpty()) {
            command[commandBytes++] = data & 0xFF;
            int operation = command[0] & 0x1F;
            if (commandBytes == COMMAND_LENGTH[operation]) {
                commandBytes = 0;
                execute(operation);
            }
        }
    }

    void reset() {
        synchronized (this) {
            motor = false;
            cylinder = 0;
            head = 0;
            nextId = 0;
            commandBytes = 0;
            seekStatus = -1;
            transfer = null;
            result.clear();
        }
        changeListener.run();
    }

    /**
     * Mounts a disk image instead of the current one.
     *
     * @param image disk image, or null to leave the drive empty
     */
    public void mount(DskImage image) {
        synchronized (this) {
            this.image = image;
            nextId = 0;
            abortRead();
        }
        changeListener.run();
    }

    /**
     * Returns the mounted disk image.
     *
     * @return disk image, or null if there is none
     */
    public DskImage getImage() {
        return image;
    }

    public boolean isMotorOn() {
        return motor;
    }

    public int getCylinder() {
        return cylinder;
    }

    /**
     * Sets the listener, which is called from any thread after the image, the motor or the cylinder changes.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    private void abortRead() {
        if (transfer != null) {
            transfer = null;
            result.clear();
            readFailure((command[1] & 7) | 0x08, 0, 0);
        }
    }

    private void execute(int operation) {
        int drive = command[1] & 3;
        // The +3 connects only the low drive-select line. Units 0 and 2 address the internal drive.
        boolean internal = (drive & 1) == 0;
        int selectedHead = (command[1] >>> 2) & 1;
        int unitHead = command[1] & 7;
        switch (operation) {
            case 3: // Specify. The +3 transfers data through the polled port.
                return;
            case 4: // Sense drive status.
                int status = unitHead;
                if (internal) {
                    status |= cylinder == 0 ? 0x10 : 0;
                    if (image != null) {
                        status |= 0x40 | (image.sides == 2 ? 0x08 : 0) | (motor ? 0x20 : 0);
                    }
                }
                result.addLast(status);
                return;
            case 7: // Recalibrate.
            case 15: // Seek.
                if (internal) {
                    cylinder = operation == 7 ? 0 : command[2];
                    selectHead(selectedHead);
                    nextId = 0;
                }
                seekStatus = 0x20 | unitHead | (internal ? 0 : 0x48);
                return;
            case 8: // Sense interrupt.
                result.addLast(seekStatus < 0 ? 0x80 : seekStatus);
                if (seekStatus >= 0) {
                    result.addLast((seekStatus & 1) == 0 ? cylinder : 0);
                    seekStatus = -1;
                }
                return;
            case 10: // Read ID.
                readId(drive, selectedHead, unitHead);
                return;
            case 2: // Read track.
            case 6: // Read data.
            case 12: // Read deleted data.
                startRead(operation, drive, selectedHead, unitHead);
                return;
            case 5: // Write data.
            case 9: // Write deleted data.
            case 13: // Format track.
                boolean ready = ready(drive);
                int writeStatus0 = unitHead | (ready ? 0 : 0x08);
                int writeStatus1 = ready ? WRITE_PROTECTED : 0;
                if (operation == 13) {
                    complete(ABNORMAL | writeStatus0, writeStatus1, 0, cylinder, selectedHead, 0, command[2]);
                } else {
                    readFailure(writeStatus0, writeStatus1, 0);
                }
                return;
            default:
                result.addLast(0x80);
        }
    }

    private boolean ready(int drive) {
        return (drive & 1) == 0 && image != null && motor;
    }

    private void selectHead(int selectedHead) {
        if (head != selectedHead) {
            head = selectedHead;
            nextId = 0;
        }
    }

    private void readId(int drive, int selectedHead, int unitHead) {
        selectHead(selectedHead);
        if (!ready(drive)) {
            complete(ABNORMAL | unitHead | 0x08, 0, 0, cylinder, selectedHead, 0, 0);
            return;
        }
        List<DskImage.Sector> sectors = image.track(cylinder, head);
        if (sectors.isEmpty()) {
            complete(ABNORMAL | unitHead, 1, 0, cylinder, head, 0, 0);
            return;
        }
        DskImage.Sector id = sectors.get(nextId);
        nextId = (nextId + 1) % sectors.size();
        int status1 = (id.status2 & 0x20) == 0 ? id.status1 & 0x21 : 0;
        complete(unitHead | (status1 == 0 ? 0 : ABNORMAL), status1, 0, id.cylinder, id.head, id.id, id.sizeCode);
    }

    private void startRead(int operation, int drive, int selectedHead, int unitHead) {
        if (!ready(drive)) {
            readFailure(unitHead | 0x08, 0, 0);
            return;
        }
        selectHead(selectedHead);
        int sizeCode = command[5];
        int endOfTrack = command[6];
        if (sizeCode > 7 || endOfTrack == 0 || (operation != 2 && endOfTrack < command[4])) {
            readFailure(unitHead, NO_DATA, 0);
            return;
        }

        ByteArrayOutputStream data = new ByteArrayOutputStream();
        boolean trackRead = operation == 2;
        boolean deleted = operation == 12;
        boolean skipDeleted = (command[0] & 0x20) != 0;
        boolean multiHead = !trackRead && (command[0] & 0x80) != 0 && selectedHead == 0 && image.sides == 2;
        DskImage.Sector last = null;
        int status1 = 0;
        int status2 = 0;
        int expectedBytes = sizeCode == 0 && command[8] != 0 ? Math.min(128, command[8]) : 128 << sizeCode;
        readSectors:
        for (int side = selectedHead; side <= (multiHead ? 1 : selectedHead); side++) {
            List<DskImage.Sector> sectors = image.track(cylinder, side);
            int first = trackRead ? 0 : side == selectedHead ? command[4] : 1;
            int afterLast = trackRead ? endOfTrack : endOfTrack + 1;
            int expectedHead = side == selectedHead ? command[3] : 1;
            for (int number = first; number < afterLast; number++) {
                DskImage.Sector sector = trackRead ? sectorAt(sectors, number) : findSector(sectors, expectedHead, number);
                if (sector == null || sector.data.length == 0) {
                    status1 = NO_DATA;
                    break readSectors;
                }
                boolean wrongMark = !trackRead && ((sector.status2 & DELETED_MARK) != 0) != deleted;
                if (wrongMark && skipDeleted) {
                    continue;
                }
                last = sector;
                data.write(sector.data, 0, Math.min(expectedBytes, sector.data.length));
                status1 = sector.status1;
                status2 = (sector.status2 & ~DELETED_MARK) | (wrongMark ? DELETED_MARK : 0);
                if (status1 != 0 || status2 != 0) {
                    break readSectors;
                }
            }
        }
        if (last == null || data.size() == 0) {
            readFailure(unitHead, status1 | NO_DATA, status2);
            return;
        }

        transfer = data.toByteArray();
        position = 0;
        if (!trackRead && status1 == 0 && status2 == 0) {
            // The +3 does not signal terminal count. A data command completes at EOT with ST1 EN set.
            status1 = END_OF_CYLINDER;
        }
        int status0 = drive | (last.head & 1) << 2 | (status1 == 0 && status2 == 0 ? 0 : ABNORMAL);
        complete(status0, status1, status2, last.cylinder, last.head, last.id, last.sizeCode);
    }

    private DskImage.Sector findSector(List<DskImage.Sector> sectors, int expectedHead, int number) {
        for (DskImage.Sector sector : sectors) {
            if (sector.cylinder == command[2] && sector.head == expectedHead
                    && sector.id == number && sector.sizeCode == command[5]) {
                return sector;
            }
        }
        return null;
    }

    private void readFailure(int unitHead, int status1, int status2) {
        complete(ABNORMAL | unitHead, status1, status2, command[2], command[3], command[4], command[5]);
    }

    private void complete(int status0, int status1, int status2, int c, int h, int r, int n) {
        result.addAll(List.of(status0, status1, status2, c, h, r, n));
    }
}
