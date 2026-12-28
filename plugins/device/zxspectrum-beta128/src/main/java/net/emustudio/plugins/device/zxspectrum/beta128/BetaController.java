/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.SECTORS_PER_TRACK;
import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.SECTOR_SIZE;

/**
 * Beta 128 registers and commands of the disk controller FD1793 which read and write sectors. Only drive A exists.
 */
@ThreadSafe
public class BetaController implements PortDevice, PassedCyclesListener {
    static final int STATUS_PORT = 0x1F;
    static final int TRACK_PORT = 0x3F;
    static final int SECTOR_PORT = 0x5F;
    static final int DATA_PORT = 0x7F;
    static final int SYSTEM_PORT = 0xFF;
    static final int[] PORTS = {STATUS_PORT, TRACK_PORT, SECTOR_PORT, DATA_PORT, SYSTEM_PORT};
    private static final Logger LOGGER = LoggerFactory.getLogger(BetaController.class);
    private static final int BUSY = 0x01;
    private static final int INDEX_OR_DRQ = 0x02;
    private static final int TRACK_ZERO = 0x04;
    private static final int RECORD_NOT_FOUND = 0x10;
    private static final int HEAD_LOADED_OR_WRITE_FAULT = 0x20;
    private static final int WRITE_PROTECTED = 0x40;
    private static final int NOT_READY = 0x80;
    // 250 kbit/s MFM transfers a byte every 32 µs. A 300 RPM disk turns five times a second.
    private static final int BYTE_CYCLES = 112;
    private static final int REVOLUTION_CYCLES = 700_000;
    private static final int INDEX_PULSE_CYCLES = 14_000;
    private static final int[] STEP_CYCLES = {21_000, 42_000, 70_000, 105_000};

    private final BooleanSupplier selected;
    private TrdImage driveA;
    private int system;
    private int track;
    private int cylinder;
    private int sector;
    private int data;
    private int direction;
    private boolean seekStatus;
    private boolean headLoaded;
    private int flags;
    private boolean interruptRequest;
    private long cycles;
    private long readyAt;
    private long seekCompleteAt;
    private byte[] transfer;
    private int transferPosition;
    private boolean writing;
    private boolean multiple;

    /**
     * Creates the controller.
     *
     * @param selected tells whether the ROM with TR-DOS is active. Otherwise, ports of the controller do not answer.
     */
    BetaController(BooleanSupplier selected) {
        this.selected = selected;
        reset();
    }

    private static int boundedCylinder(int cylinder) {
        return Math.max(0, Math.min(79, cylinder));
    }

    private static int crcByte(int crc, int value) {
        crc ^= value << 8;
        for (int bit = 0; bit < 8; bit++) {
            crc = ((crc << 1) ^ ((crc & 0x8000) != 0 ? 0x1021 : 0)) & 0xFFFF;
        }
        return crc;
    }

    @Override
    public boolean canRead(int port) {
        return selected.getAsBoolean();
    }

    @Override
    public boolean canWrite(int port) {
        return selected.getAsBoolean();
    }

    /**
     * Mounts a disk image instead of the current one. If it fails, the current one stays mounted.
     *
     * @param path file with the image
     * @throws IOException if the image cannot be opened, or the current one cannot be closed
     */
    public synchronized void mount(Path path) throws IOException {
        if (getImage().filter(path.toAbsolutePath().normalize()::equals).isPresent()) {
            return;
        }
        TrdImage replacement = TrdImage.mount(path);
        try {
            eject();
        } catch (IOException failure) {
            try {
                replacement.close();
            } catch (IOException closeError) {
                failure.addSuppressed(closeError);
            }
            throw failure;
        }
        driveA = replacement;
    }

    /**
     * Unmounts the disk image. Nothing happens if there is none.
     *
     * @throws IOException if the image cannot be closed
     */
    public synchronized void eject() throws IOException {
        try (TrdImage ejected = driveA) {
            driveA = null;
            if (ejected != null && busy() && (system & 3) == 0) {
                fail(RECORD_NOT_FOUND);
            }
        }
    }

    /**
     * Returns the mounted disk image.
     *
     * @return absolute path of the image, or empty if there is none
     */
    public synchronized Optional<Path> getImage() {
        return Optional.ofNullable(driveA).map(TrdImage::path);
    }

    /**
     * Tells whether the mounted disk image is write-protected, because its file is read-only.
     *
     * @return true if it is; false if it can be written or there is none
     */
    public synchronized boolean isWriteProtected() {
        return driveA != null && !driveA.writable();
    }

    synchronized void reset() {
        system = 0x3C;
        cycles = 0;
        resetRegisters();
        cylinder = 0;
    }

    private void resetRegisters() {
        track = 0;
        sector = 1;
        data = 0;
        direction = 1;
        seekStatus = true;
        headLoaded = false;
        flags = 0;
        finish();
        interruptRequest = false;
    }

    @Override
    public synchronized void passedCycles(long elapsed) {
        cycles += elapsed;
        if (seekCompleteAt > 0 && cycles >= seekCompleteAt) {
            finish();
        }
    }

    @Override
    public synchronized Byte read(int port) {
        return (byte) readRegister(port);
    }

    private int readRegister(int port) {
        switch (port & 0xFF) {
            case STATUS_PORT:
                return readStatus();
            case TRACK_PORT:
                return track;
            case SECTOR_PORT:
                return sector;
            case DATA_PORT:
                return readByte();
            case SYSTEM_PORT:
                return (interruptRequest ? 0x80 : 0) | (dataRequested() ? 0x40 : 0);
            default:
                return 0xFF;
        }
    }

    @Override
    public synchronized void write(int port, Byte value) {
        int registerValue = value & 0xFF;
        switch (port & 0xFF) {
            case STATUS_PORT:
                command(registerValue);
                break;
            case TRACK_PORT:
                if (!busy()) {
                    track = registerValue;
                }
                break;
            case SECTOR_PORT:
                if (!busy()) {
                    sector = registerValue;
                }
                break;
            case DATA_PORT:
                writeByte(registerValue);
                break;
            case SYSTEM_PORT:
                if ((registerValue & 4) == 0) {
                    resetRegisters();
                } else if (busy() && ((system ^ registerValue) & 0x13) != 0) {
                    fail(RECORD_NOT_FOUND);
                }
                system = registerValue;
                break;
            default:
                break;
        }
    }

    private int readStatus() {
        interruptRequest = false;
        int status = flags | (busy() ? BUSY : 0);
        TrdImage image = selectedImage();
        if (image == null) {
            status |= NOT_READY;
        }
        if (seekStatus) {
            if (image == null || cycles % REVOLUTION_CYCLES < INDEX_PULSE_CYCLES) {
                status |= INDEX_OR_DRQ;
            }
            if (cylinder == 0) {
                status |= TRACK_ZERO;
            }
            if (headLoaded && (system & 0x08) != 0) {
                status |= HEAD_LOADED_OR_WRITE_FAULT;
            }
            if (image != null && !image.writable()) {
                status |= WRITE_PROTECTED;
            }
        } else if (dataRequested()) {
            status |= INDEX_OR_DRQ;
        }
        return status;
    }

    private void command(int command) {
        int operation = command & 0xF0;
        if (operation == 0xD0) {
            if (!busy()) {
                seekStatus = true;
                flags = 0;
            }
            finish();
            interruptRequest = (command & 0x08) != 0;
            return;
        }
        if (busy() || (system & 4) == 0) {
            return;
        }

        interruptRequest = false;
        flags = 0;
        seekStatus = operation < 0x80;
        if (seekStatus) {
            seek(command);
        } else if (operation < 0xC0) {
            writing = (command & 0x20) != 0;
            multiple = (command & 0x10) != 0;
            if ((command & 0x02) != 0 && ((command >>> 3) & 1) != head()) {
                fail(RECORD_NOT_FOUND);
            } else {
                startSector();
            }
        } else if (operation == 0xC0) {
            readAddress();
        } else {
            // A sector dump cannot represent arbitrary track formats or address marks.
            fail(RECORD_NOT_FOUND);
        }
    }

    private void seek(int command) {
        int operation = command & 0xE0;
        int originalCylinder = cylinder;
        headLoaded = (command & 0x0C) != 0;
        if (operation == 0) {
            boolean restore = (command & 0x10) == 0;
            int destination = restore ? 0 : data;
            direction = destination >= track ? 1 : -1;
            cylinder = restore ? 0 : boundedCylinder(cylinder + destination - track);
            track = destination;
        } else {
            if (operation != 0x20) {
                direction = operation == 0x40 ? 1 : -1;
            }
            cylinder = boundedCylinder(cylinder + direction);
            if ((command & 0x10) != 0) {
                track = (track + direction) & 0xFF;
            }
        }
        TrdImage image = selectedImage();
        if ((command & 4) != 0 && (image == null || track != cylinder || cylinder >= image.geometry().cylinders)) {
            flags = RECORD_NOT_FOUND;
        }
        seekCompleteAt = cycles + Math.max(1, Math.abs(originalCylinder - cylinder)) * STEP_CYCLES[command & 3];
    }

    private void startSector() {
        TrdImage image = selectedImage();
        if (!sectorExists(image, sector) || track != cylinder) {
            fail(RECORD_NOT_FOUND);
            return;
        }
        if (writing && !image.writable()) {
            fail(WRITE_PROTECTED);
            return;
        }
        try {
            beginTransfer(writing ? new byte[SECTOR_SIZE] : image.readSector(cylinder, head(), sector));
        } catch (IOException failure) {
            LOGGER.warn("Cannot read Beta 128 sector", failure);
            fail(RECORD_NOT_FOUND);
        }
    }

    private void readAddress() {
        TrdImage image = selectedImage();
        int currentSector = 1 + (int) (cycles % REVOLUTION_CYCLES * SECTORS_PER_TRACK / REVOLUTION_CYCLES);
        if (!sectorExists(image, currentSector)) {
            fail(RECORD_NOT_FOUND);
            return;
        }
        byte[] address = {(byte) cylinder, (byte) head(), (byte) currentSector, 1, 0, 0};
        int crc = 0xFFFF;
        int[] idMark = {0xA1, 0xA1, 0xA1, 0xFE};
        for (int value : idMark) {
            crc = crcByte(crc, value);
        }
        for (int i = 0; i < 4; i++) {
            crc = crcByte(crc, Byte.toUnsignedInt(address[i]));
        }
        address[4] = (byte) (crc >>> 8);
        address[5] = (byte) crc;
        sector = cylinder;
        writing = false;
        multiple = false;
        beginTransfer(address);
    }

    private boolean sectorExists(TrdImage image, int sectorNumber) {
        return image != null && cylinder < image.geometry().cylinders && head() < image.geometry().sides
                && sectorNumber >= 1 && sectorNumber <= SECTORS_PER_TRACK;
    }

    private void beginTransfer(byte[] bytes) {
        transfer = bytes;
        transferPosition = 0;
        readyAt = cycles + BYTE_CYCLES;
    }

    private int readByte() {
        if (!writing && dataRequested()) {
            data = Byte.toUnsignedInt(transfer[transferPosition]);
            advanceTransfer();
        }
        return data;
    }

    private void writeByte(int value) {
        data = value;
        if (writing && dataRequested()) {
            transfer[transferPosition] = (byte) value;
            advanceTransfer();
        }
    }

    private void advanceTransfer() {
        transferPosition++;
        readyAt += BYTE_CYCLES;
        if (transferPosition < transfer.length) {
            return;
        }
        if (writing) {
            try {
                selectedImage().writeSector(cylinder, head(), sector, transfer);
            } catch (IOException failure) {
                LOGGER.warn("Cannot write Beta 128 sector", failure);
                fail(HEAD_LOADED_OR_WRITE_FAULT);
                return;
            }
        }
        if (multiple) {
            sector++;
            startSector();
        } else {
            finish();
        }
    }

    private TrdImage selectedImage() {
        return (system & 3) == 0 ? driveA : null;
    }

    private int head() {
        return (system & 0x10) == 0 ? 1 : 0;
    }

    private boolean busy() {
        return transfer != null || seekCompleteAt > 0;
    }

    private boolean dataRequested() {
        return transfer != null && cycles >= readyAt;
    }

    private void fail(int status) {
        flags |= status;
        finish();
    }

    private void finish() {
        transfer = null;
        seekCompleteAt = 0;
        interruptRequest = true;
    }
}
