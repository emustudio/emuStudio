/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * One floppy drive: the mounted image, the head position and the two status registers of the controller.
 * <p>
 * Status register 1 (port 1):
 * <pre>
 *   7   6   5   4   3   2   1   0
 * +---+---+---+---+---+---+---+---+
 * | R | Z | I | X | X | H | M | W |
 * +---+---+---+---+---+---+---+---+
 *
 * W - When 0, write circuit ready to write another byte.
 * M - When 0, head movement is allowed
 * H - When 0, indicates head is loaded for read/write
 * X - not used (0 if the drive is selected)
 * I - When 0, indicates interrupts enabled
 * Z - When 0, indicates head is on track 0
 * R - When 0, indicates that read circuit has new byte to read
 * </pre>
 * Status register 2 (port 2):
 * <pre>
 * +---+---+---+---+---+---+---+---+
 * | X | X |  Sector Number    | T |
 * +---+---+---+---+---+---+---+---+
 *
 * Sector number = binary of the sector number currently under the head, 0-31.
 * T = Sector True, is a 0 when the sector is positioned to read or write.
 * </pre>
 */
@ThreadSafe
public class Drive {
    public static final byte ALIVE_DRIVE = (byte) 0b11100101;
    public static final byte SECTOR0 = (byte) 0b11000001;
    public static final int MASK_TRACK0 = 0b10111111;
    public static final int MASK_INTERRUPTS = 0b11011111;
    public static final int MASK_HEAD_LOAD = 0b11111011;
    public static final int MASK_DATA_AVAILABLE = 0b01111111;
    private static final Logger LOGGER = LoggerFactory.getLogger(Drive.class);

    /**
     * Operation with the CP/M file system of a mounted image.
     *
     * @param <T> result type
     */
    public interface CpmOperation<T> {
        T run(DriveIO driveIO) throws IOException;
    }

    private final int index;
    private final ControllerType type;
    private final ByteBuffer byteBuffer = ByteBuffer.allocate(1);

    @GuardedBy("this")
    private int sectorSize;
    @GuardedBy("this")
    private int sectorsPerTrack;
    @GuardedBy("this")
    private Path image;
    @GuardedBy("this")
    private FileChannel channel;
    @GuardedBy("this")
    private boolean readOnly; // the image file cannot be written
    @GuardedBy("this")
    private boolean writeProtected;
    @GuardedBy("this")
    private boolean selected;
    @GuardedBy("this")
    private int track;
    @GuardedBy("this")
    private int sector;
    @GuardedBy("this")
    private int sectorOffset;
    @GuardedBy("this")
    private int writeBytesRemaining;
    @GuardedBy("this")
    private boolean sectorTrue = true; // SR0 alternation
    @GuardedBy("this")
    private boolean interruptsEnabled;
    @GuardedBy("this")
    private byte port1status;
    @GuardedBy("this")
    private byte port2status;

    public Drive(int index, ControllerType type, int sectorSize, int sectorsPerTrack) {
        FloppySettings.checkGeometry(sectorSize, sectorsPerTrack);
        this.index = index;
        this.type = Objects.requireNonNull(type);
        this.sectorSize = sectorSize;
        this.sectorsPerTrack = sectorsPerTrack;
        reset();
    }

    public int getIndex() {
        return index;
    }

    public char getLetter() {
        return (char) ('A' + index);
    }

    public synchronized int getSectorSize() {
        return sectorSize;
    }

    public synchronized int getSectorsPerTrack() {
        return sectorsPerTrack;
    }

    /**
     * Changes the geometry of the drive. The head returns to track 0 and the drive is deselected; the image stays
     * mounted.
     *
     * @param sectorSize      sector size in bytes
     * @param sectorsPerTrack sectors per track
     */
    public synchronized void setGeometry(int sectorSize, int sectorsPerTrack) {
        FloppySettings.checkGeometry(sectorSize, sectorsPerTrack);
        this.sectorSize = sectorSize;
        this.sectorsPerTrack = sectorsPerTrack;
        reset();
    }

    /**
     * Mounts an image. A previously mounted image is unmounted. If the image is not writable, it is mounted read-only.
     *
     * @param image disk image file
     * @throws IOException if the image cannot be opened, or is too small for a minidisk of 88-MDS
     */
    public synchronized void mount(Path image) throws IOException {
        Objects.requireNonNull(image);
        if (!Files.isRegularFile(image) || !Files.isReadable(image)) {
            throw new FileNotFoundException("Image file is not readable or does not exist: " + image);
        }
        if (type == ControllerType.MDS && Files.size(image) < ControllerType.MINIDISK_IMAGE_SIZE) {
            throw new IOException("Minidisk image must have at least " + ControllerType.MINIDISK_IMAGE_SIZE + " bytes: " + image);
        }
        FileChannel opened;
        boolean openedReadOnly = !Files.isWritable(image);
        if (openedReadOnly) {
            opened = FileChannel.open(image, READ);
        } else {
            try {
                opened = FileChannel.open(image, READ, WRITE);
            } catch (AccessDeniedException e) {
                opened = FileChannel.open(image, READ);
                openedReadOnly = true;
            }
        }
        umount();
        this.image = image;
        this.channel = opened;
        this.readOnly = openedReadOnly;
    }

    /**
     * Unmounts the image and deselects the drive. Does nothing if no image is mounted.
     */
    public synchronized void umount() {
        deselect();
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException e) {
                LOGGER.error("[drive={}] Could not close disk image {}", getLetter(), image, e);
            }
        }
        channel = null;
        image = null;
        readOnly = false;
    }

    public synchronized boolean isMounted() {
        return image != null;
    }

    public synchronized Optional<Path> getImage() {
        return Optional.ofNullable(image);
    }

    /**
     * @return true if the image cannot be changed, because its file is read-only or the drive is write-protected
     */
    public synchronized boolean isReadOnly() {
        return readOnly || writeProtected;
    }

    public synchronized boolean isWriteProtected() {
        return writeProtected;
    }

    /**
     * Protects images in the drive from writing. The computer does not notice it; the written data are ignored.
     *
     * @param writeProtected true if images must not be changed
     */
    public synchronized void setWriteProtected(boolean writeProtected) {
        this.writeProtected = writeProtected;
    }

    public synchronized boolean isSelected() {
        return selected;
    }

    /**
     * Selects the drive.
     *
     * @return true if the drive was selected; false if no image is mounted
     */
    public synchronized boolean select() {
        if (image == null) {
            LOGGER.warn("[drive={}] Could not select drive; image is not mounted", getLetter());
            return false;
        }
        selected = true;
        port1status = ALIVE_DRIVE;
        port2status = SECTOR0;
        sector = 0;
        sectorOffset = sectorSize;
        writeBytesRemaining = 0;
        if (track == 0) {
            port1status &= MASK_TRACK0;
        }
        if (interruptsEnabled) {
            port1status &= MASK_INTERRUPTS;
        }
        if (type == ControllerType.MDS) {
            port1status &= MASK_HEAD_LOAD;
            port1status &= MASK_DATA_AVAILABLE;
        }
        return true;
    }

    public synchronized void deselect() {
        selected = false;
        writeBytesRemaining = 0;
        port1status = ControllerType.NO_DRIVE_STATUS;
    }

    public synchronized byte getPort1status() {
        return port1status;
    }

    public synchronized byte getPort2status() {
        if (isHeadLoaded()) {
            return port2status;
        }
        return (byte) 0xFF; // When head is not loaded, real hardware returns 0xFF
    }

    /**
     * Executes a command written to port 2.
     *
     * @param value command bits
     */
    public synchronized void writeToPort2(int value) {
        if ((value & 0x01) != 0) {
            // Step head in
            writeBytesRemaining = 0;
            if (type != ControllerType.MDS || track < ControllerType.MINIDISK_TRACKS - 1) {
                track++;
            }
            port1status |= (byte) ~MASK_TRACK0;
            sector = 0;
            sectorOffset = sectorSize;
            port2status = SECTOR0;
        }
        if ((value & 0x02) != 0) {
            // Step head out
            writeBytesRemaining = 0;
            track = Math.max(0, track - 1);
            if (track == 0) {
                port1status &= MASK_TRACK0;
            }
            sector = 0;
            sectorOffset = sectorSize;
            port2status = SECTOR0;
        }
        if ((value & 0x04) != 0) {
            // Head load
            port1status &= MASK_HEAD_LOAD;
            port1status &= MASK_DATA_AVAILABLE;
            port2status = (byte) ((sector << 1) & 0x3E | 0xC0);
            if (sectorOffset != 0) {
                port2status |= 1; // SR0 = false
            }
        }
        if ((value & 0x08) != 0 && type != ControllerType.MDS) {
            // Head unload
            writeBytesRemaining = 0;
            port1status |= (byte) ~MASK_HEAD_LOAD;
            port1status |= (byte) ~MASK_DATA_AVAILABLE;
            sector = 0;
            sectorOffset = sectorSize;
            port2status = SECTOR0;
        }
        if ((value & 0x10) != 0) {
            interruptsEnabled = true;
            port1status &= MASK_INTERRUPTS;
        }
        if ((value & 0x20) != 0) {
            interruptsEnabled = false;
            port1status |= (byte) ~MASK_INTERRUPTS;
        }
        if ((value & 0x80) != 0) {
            // Write sequence start
            writeBytesRemaining = sectorSize;
            sectorOffset = 0;
            port2status &= (byte) 0xFE; // SR0 = true
            port1status &= (byte) 0xFE; // enter new write data on
        }
    }

    /**
     * Moves the head to the next sector if the head is loaded. Each sector is reported twice: once as "not true", then
     * as "true", which is when it can be read or written.
     *
     * @return true if the drive moved to a new sector and its interrupts are enabled
     */
    public synchronized boolean nextSectorIfHeadIsLoaded() {
        boolean interrupt = false;
        if (isHeadLoaded()) {
            if (sectorTrue) {
                writeBytesRemaining = 0;
                sector = (sector + 1) % sectorsPerTrack;
                sectorOffset = sectorSize;
                interrupt = interruptsEnabled;
            }
            port2status = (byte) (((sector << 1) & 0x3E) | 0xC0 | (sectorTrue ? 1 : 0));
            sectorTrue = !sectorTrue;
        }
        return interrupt;
    }

    public synchronized void writeData(int data) {
        if (image == null) {
            return;
        }
        if (sectorOffset == sectorSize) {
            writeBytesRemaining = 0;
            port1status |= 1; // ENWD off
            port2status &= (byte) 0xFE; // SR0 = true
            return;
        }
        if (!isReadOnly()) {
            byteBuffer.clear();
            byteBuffer.put((byte) data).flip();
            try {
                channel.write(byteBuffer, position(sectorOffset));
            } catch (IOException e) {
                LOGGER.error("[drive={}] Could not write to disk image {}", getLetter(), image, e);
            }
        }
        sectorOffset++;
        if (writeBytesRemaining > 0) {
            writeBytesRemaining--;
        }
        if (type == ControllerType.MDS && sectorOffset == sectorSize) {
            port1status |= 1; // the minidisk controller ends the write after the last byte
        }
        port2status |= 1;
    }

    /**
     * Reads a byte at the head position and moves the position to the next byte. Bytes outside the image read as 0.
     *
     * @return the byte; 0 if no image is mounted
     */
    public synchronized byte readData() {
        if (image == null) {
            return 0;
        }
        int offset = (sectorOffset == sectorSize) ? 0 : sectorOffset;
        byte result = 0;
        byteBuffer.clear();
        try {
            if (channel.read(byteBuffer, position(offset)) == 1) {
                result = byteBuffer.get(0);
            }
        } catch (IOException e) {
            LOGGER.error("[drive={}] Could not read from disk image {}", getLetter(), image, e);
        }
        sectorOffset = (sectorOffset == sectorSize) ? 1 : (sectorOffset + 1);
        if (sectorOffset == sectorSize) {
            port2status &= (byte) 0xFE;
        } else {
            port2status |= 1;
        }
        return result;
    }

    public synchronized int getTrack() {
        return track;
    }

    public synchronized int getSector() {
        return sector;
    }

    public synchronized int getOffset() {
        return sectorOffset == sectorSize ? 0 : sectorOffset;
    }

    public synchronized boolean isInterruptsEnabled() {
        return interruptsEnabled;
    }

    /**
     * @return true if the guest is writing a sector right now
     */
    public synchronized boolean isWriting() {
        return writeBytesRemaining > 0;
    }

    public synchronized DriveParameters getParameters() {
        return new DriveParameters(port1status, port2status, track, sector, getOffset());
    }

    /**
     * Moves the head to track 0 and deselects the drive. The image stays mounted.
     */
    public synchronized void reset() {
        selected = false;
        track = 0;
        sector = 0;
        writeBytesRemaining = 0;
        sectorOffset = sectorSize;
        sectorTrue = true;
        port1status = ControllerType.NO_DRIVE_STATUS;
        port2status = SECTOR0;
        interruptsEnabled = false;
    }

    /**
     * Accesses the CP/M file system of the mounted image, while the guest cannot use the drive.
     * <p>
     * Writes are staged and written to the image only if the operation succeeds.
     *
     * @param format    CP/M format of the image
     * @param write     true if the operation writes to the image
     * @param operation the operation
     * @param <T>       result type
     * @return the result of the operation
     * @throws IOException if the image is not mounted, is read-only, does not match the format, the guest is writing
     *                     to it, or the operation fails
     */
    public synchronized <T> T accessCpm(CpmFormat format, boolean write, CpmOperation<T> operation) throws IOException {
        if (image == null) {
            throw new IOException("Drive " + getLetter() + " has no image mounted");
        }
        if (write && isReadOnly()) {
            throw new IOException("Image in drive " + getLetter() + " is read-only");
        }
        if (write && isWriting()) {
            throw new IOException("The computer is writing to drive " + getLetter() + "; try it again");
        }
        if (format.sectorSize != sectorSize || format.dpb.driveSpt != sectorsPerTrack) {
            throw new IOException("CP/M format " + format.id + " (" + format.sectorSize + " B sectors, "
                    + format.dpb.driveSpt + " sectors per track) does not match drive " + getLetter() + " ("
                    + sectorSize + " B sectors, " + sectorsPerTrack + " sectors per track)");
        }
        if (!format.hasDirectory(channel.size())) {
            throw new IOException("Image in drive " + getLetter() + " is too small for CP/M format " + format.id);
        }
        try (DriveIO driveIO = DriveIO.forMountedImage(format, channel)) {
            T result = operation.run(driveIO);
            if (write) {
                driveIO.commit();
            }
            return result;
        }
    }

    private boolean isHeadLoaded() {
        return (port1status & ~MASK_HEAD_LOAD & 0xFF) == 0;
    }

    private long position(int offset) {
        return (long) sectorsPerTrack * sectorSize * track + (long) sectorSize * sector + offset;
    }
}
