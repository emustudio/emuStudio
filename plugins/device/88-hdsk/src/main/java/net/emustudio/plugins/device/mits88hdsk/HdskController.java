/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * HDSK controller of the simh AltairZ80 emulator. The computer sends a command with the drive, sector, track and memory
 * address to the port, and the controller copies the sector between the memory and the image when the result is read.
 */
final class HdskController implements DeviceContext<Byte>, DriveController {
    static final int PORT = 0xFD;
    static final int DRIVE_COUNT = 16;
    static final int RESET = 1;
    static final int READ = 2;
    static final int WRITE = 3;
    static final int PARAM = 4;
    static final int OK = 0;
    static final int ERROR = 1;
    private static final Logger LOGGER = LoggerFactory.getLogger(HdskController.class);

    private final MemoryContext<Byte> memory;
    private final HardDisk[] drives = new HardDisk[DRIVE_COUNT];
    private final int[] command = new int[6];
    private byte[] parameters = new byte[0];
    private int lastCommand;
    private int commandPosition;
    private int parameterPosition;
    private int lastTransfer; // for the user; 0 if there was none
    private int lastResult;
    private int lastDrive;
    private int lastTrack;
    private int lastSector;
    private volatile Runnable changeListener = () -> {
    };

    HdskController(MemoryContext<Byte> memory) {
        this.memory = memory;
        Arrays.setAll(drives, ignored -> new HardDisk());
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public int getDriveCount() {
        return DRIVE_COUNT;
    }

    @Override
    public String getDriveName(int drive) {
        return String.valueOf((char) ('A' + drive));
    }

    @Override
    public synchronized Optional<Path> getImage(int drive) {
        return Optional.ofNullable(drives[drive].getImagePath());
    }

    @Override
    public synchronized boolean isReadOnly(int drive) {
        return drives[drive].isReadOnly();
    }

    @Override
    public synchronized void attach(int drive, Path image, boolean readOnly) throws IOException {
        drives[drive].attach(image, readOnly);
        changeListener.run();
    }

    @Override
    public synchronized void detach(int drive) throws IOException {
        drives[drive].close();
        changeListener.run();
    }

    @Override
    public void createImage(Path image) throws IOException {
        Files.createFile(image); // the disk is empty, sectors are added by writing
    }

    @Override
    public synchronized int getSectorSize(int drive) {
        return drives[drive].getSectorSize();
    }

    @Override
    public synchronized int getSectorsPerTrack(int drive) {
        return drives[drive].getSectorsPerTrack();
    }

    @Override
    public synchronized int getTracks(int drive) {
        try {
            return drives[drive].getTracks();
        } catch (IOException e) {
            LOGGER.warn("Cannot find out the size of the image in drive {}", getDriveName(drive), e);
            return 0;
        }
    }

    @Override
    public boolean isGeometryEditable() {
        return true;
    }

    @Override
    public synchronized void setGeometry(int drive, int sectorSize, int sectorsPerTrack) {
        drives[drive].configure(sectorSize, sectorsPerTrack);
        changeListener.run();
    }

    @Override
    public synchronized String getActivity() {
        if (lastTransfer == 0) {
            return "none";
        }
        return "Drive " + getDriveName(lastDrive) + ": " + (lastTransfer == READ ? "read" : "write") + " track "
                + lastTrack + ", sector " + lastSector + (lastResult == OK ? "" : " (error)");
    }

    @Override
    public CpmFormat getCpmFormat() {
        return HdskCpmFormat.SIMH;
    }

    @Override
    public synchronized <T> T accessCpm(int drive, Path image, boolean write, CpmOperation<T> operation) throws IOException {
        HardDisk disk = drives[drive];
        if (!image.equals(disk.getImagePath())) {
            throw new IOException("Drive " + getDriveName(drive) + " has a different image");
        }
        if (!HdskCpmFormat.supportsSimhGeometry(disk.getSectorSize(), disk.getSectorsPerTrack())) {
            throw new IOException("CP/M files need " + HardDisk.DEFAULT_SECTOR_SIZE + "-byte sectors and "
                    + HardDisk.DEFAULT_SECTORS_PER_TRACK + " sectors per track");
        }
        if (write && disk.isReadOnly()) {
            throw new IOException("The image is write protected");
        }
        if (write && (lastCommand == READ || lastCommand == WRITE)) {
            throw new IOException("The computer is transferring data; try it again");
        }
        return MountedCpm.access(HdskCpmFormat.SIMH, disk.imageChannel(), write, operation);
    }

    @Override
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    @Override
    public synchronized void reset() {
        resetCommand();
        Arrays.fill(command, 0);
    }

    @Override
    public synchronized Byte read(int portAddress) {
        if ((lastCommand == READ || lastCommand == WRITE) && commandPosition == command.length) {
            lastTransfer = lastCommand;
            lastResult = executeTransfer();
            resetCommand();
            changeListener.run();
            return (byte) lastResult;
        }
        if (lastCommand == PARAM && parameterPosition < parameters.length) {
            byte result = parameters[parameterPosition++];
            if (parameterPosition == parameters.length) {
                resetCommand();
            }
            return result;
        }
        return (byte) OK;
    }

    @Override
    public synchronized void write(int portAddress, Byte value) {
        int unsigned = value & 0xFF;
        if (lastCommand == PARAM) {
            parameters = parameterBlock(unsigned < DRIVE_COUNT ? unsigned : 0);
            parameterPosition = 0;
            return;
        }
        if (lastCommand == READ || lastCommand == WRITE) {
            if (commandPosition < command.length) {
                command[commandPosition++] = unsigned;
            } else {
                resetCommand();
            }
            return;
        }
        if (unsigned >= RESET && unsigned <= PARAM) {
            lastCommand = unsigned;
            commandPosition = 0;
            parameterPosition = 0;
            if (unsigned == RESET) {
                Arrays.fill(command, 0);
            }
        } else {
            lastCommand = RESET;
            commandPosition = 0;
        }
    }

    private int executeTransfer() {
        int driveIndex = command[0] < DRIVE_COUNT ? command[0] : 0;
        HardDisk disk = drives[driveIndex];
        int sector = command[1];
        int track = command[2] | (command[3] << 8);
        lastDrive = driveIndex;
        lastTrack = track;
        lastSector = sector;
        if (!disk.isAttached()) {
            return ERROR;
        }
        int dma = command[4] | (command[5] << 8);
        try {
            if (sector >= disk.getSectorsPerTrack()) {
                sector = 0;
            }
            if (track >= disk.getTracks()) {
                track = 0;
            }
            if (lastCommand == READ) {
                byte[] data = disk.read(track, sector);
                for (int i = 0; i < data.length; i++) {
                    memory.write((dma + i) & 0xFFFF, data[i]);
                }
            } else {
                byte[] data = new byte[disk.getSectorSize()];
                for (int i = 0; i < data.length; i++) {
                    data[i] = memory.read((dma + i) & 0xFFFF);
                }
                disk.write(track, sector, data);
            }
            return OK;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Cannot access the image in drive {}", getDriveName(driveIndex), e);
            return ERROR;
        }
    }

    private byte[] parameterBlock(int driveIndex) {
        HardDisk disk = drives[driveIndex];
        try {
            int ratio = disk.getSectorSize() / 128;
            int spt = disk.getSectorsPerTrack() * ratio;
            int psh = Integer.numberOfTrailingZeros(ratio);
            long reserved = 6L * spt * 128;
            long blocks = Math.max(1, (disk.getCapacity() - reserved) / 4096);
            int dsm = (int) Math.min(0xFFFF, blocks - 1);
            return new byte[]{
                    (byte) spt, (byte) (spt >>> 8), 5, 0x1F, 1,
                    (byte) dsm, (byte) (dsm >>> 8), (byte) 0xFF, 3,
                    (byte) 0xFF, 0, 0, 0, 6, 0, (byte) psh, (byte) (ratio - 1),
                    (byte) disk.getSectorSize(), (byte) (disk.getSectorSize() >>> 8)
            };
        } catch (IOException e) {
            throw new IllegalStateException("Could not build HDSK parameter block", e);
        }
    }

    private void resetCommand() {
        lastCommand = 0;
        commandPosition = 0;
        parameterPosition = 0;
    }

    @Override
    public synchronized void close() {
        for (HardDisk drive : drives) {
            try {
                drive.close();
            } catch (IOException e) {
                LOGGER.warn("Cannot close a disk image", e);
            }
        }
        reset();
    }
}
