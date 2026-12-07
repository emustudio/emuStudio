/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.SectorOps;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;
import static net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFileSystem.STATUS_UNUSED;

/**
 * Drive raw I/O
 * <p>
 * Performs raw disk operations
 */
public class DriveIO implements AutoCloseable {
    public final CpmFormat cpmFormat;
    public final SectorOps sectorOps;

    private final FileChannel channel;

    public DriveIO(Path imageFile, CpmFormat cpmFormat, OpenOption... openOptions) throws IOException {
        this.cpmFormat = Objects.requireNonNull(cpmFormat, "CP/M format is required");
        this.sectorOps = cpmFormat.sectorOps;
        this.channel = FileChannel.open(Objects.requireNonNull(imageFile, "Image file is not set"), openOptions);
    }

    /**
     * Formats disk (creates new disk image file).
     *
     * @param imageFile disk image file name
     * @param cpmFormat CP/M format
     */
    public static void format(Path imageFile, CpmFormat cpmFormat) throws IOException {
        long fileSize = (long) cpmFormat.tracks * cpmFormat.sectorSize * cpmFormat.dpb.driveSpt;
        ByteBuffer unused = ByteBuffer.allocate(8192);
        Arrays.fill(unused.array(), (byte) STATUS_UNUSED);

        DriveIO io = new DriveIO(imageFile, cpmFormat, CREATE_NEW, WRITE);
        try (FileChannel channel = io.channel) {
            for (long remaining = fileSize; remaining > 0; remaining -= unused.capacity()) {
                unused.clear().limit((int) Math.min(remaining, unused.capacity()));
                while (unused.hasRemaining()) {
                    channel.write(unused);
                }
            }

            // Some BIOSes check sector headers, stop bytes and checksums even on an empty disk.
            unused.clear().limit(CpmFormat.RECORD_SIZE);
            Position position = cpmFormat.blockToPosition(0);
            long records = cpmFormat.dataRecordCount();
            for (long i = 0; i < records; i++) {
                io.writeRecord(position, unused);
                position.next(cpmFormat.dpb.spt);
            }
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(imageFile);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Reads a CP/M "record".
     * <p>
     * It is a raw sector stripped from prefix & suffix.
     * It does not check validity.
     *
     * @param position logical position
     * @return record data
     * @throws IOException on reading error
     */
    public ByteBuffer readRecord(Position position) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocateDirect(cpmFormat.sectorSize);
        channel.position(cpmFormat.positionToOffset(position));
        if (channel.read(buffer) != cpmFormat.sectorSize) {
            throw new IOException("Could not read whole sector! (" + position + ")");
        }
        return sectorOps.toRecord(buffer.flip(), position);
    }

    /**
     * Writes a CP/M "record"
     *
     * @param position logical position
     * @param data     record data
     * @throws IOException              on writing error
     * @throws IllegalArgumentException if sector data does not have expected size (sector size)
     */
    public void writeRecord(Position position, ByteBuffer data) throws IOException {
        int translatedSector = cpmFormat.sectorSkewTable[position.sector];
        ByteBuffer sector = sectorOps.toSector(data.duplicate(), position, translatedSector);
        channel.position(cpmFormat.positionToOffset(position));
        int expected = sector.remaining();
        if (channel.write(sector) != expected) {
            throw new IOException("Could not write whole sector! (" + position + ")");
        }
    }

    /**
     * Reads a block
     *
     * @param blockNumber block number
     * @return list of records in a block
     * @throws IOException on reading error
     */
    public List<ByteBuffer> readBlock(int blockNumber) throws IOException {
        Position position = cpmFormat.blockToPosition(blockNumber);
        List<ByteBuffer> block = new ArrayList<>();
        for (int counter = 0; counter < cpmFormat.recordsPerBlock; counter++) {
            block.add(readRecord(position));
            position.next(cpmFormat.dpb.spt);
        }
        return block;
    }

    /**
     * Writes a block
     *
     * @param blockNumber block number
     * @param records     list of records
     * @throws IOException on writing error
     */
    public void writeBlock(int blockNumber, List<ByteBuffer> records) throws IOException {
        if (records.size() > cpmFormat.recordsPerBlock) {
            throw new IllegalArgumentException("Too many sectors per block");
        }

        Position position = cpmFormat.blockToPosition(blockNumber);
        for (ByteBuffer record : records) {
            writeRecord(position, record);
            position.next(cpmFormat.dpb.spt);
        }
    }

    @Override
    public void close() throws Exception {
        channel.close();
    }
}
