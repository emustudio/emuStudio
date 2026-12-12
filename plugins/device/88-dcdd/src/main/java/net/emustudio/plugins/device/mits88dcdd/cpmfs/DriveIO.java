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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final Map<Long, ByteBuffer> pendingWrites;

    public DriveIO(Path imageFile, CpmFormat cpmFormat, OpenOption... openOptions) throws IOException {
        this(Objects.requireNonNull(cpmFormat, "CP/M format is required"), FileChannel.open(Objects.requireNonNull(imageFile, "Image file is not set"), openOptions), null);
    }

    private DriveIO(CpmFormat cpmFormat, FileChannel channel, Map<Long, ByteBuffer> pendingWrites) {
        this.cpmFormat = cpmFormat;
        this.sectorOps = cpmFormat.sectorOps;
        this.channel = channel;
        this.pendingWrites = pendingWrites;
    }

    /** Stages writes against the channel owned and locked by the mounted drive. */
    public static DriveIO forMountedImage(CpmFormat format, FileChannel channel) {
        return new DriveIO(format, channel, new LinkedHashMap<>());
    }

    /**
     * Formats disk (creates new disk image file).
     *
     * @param imageFile disk image file name
     * @param cpmFormat CP/M format
     */
    public static void format(Path imageFile, CpmFormat cpmFormat) throws IOException {
        long fileSize = cpmFormat.imageSize();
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
        long offset = cpmFormat.positionToOffset(position);
        ByteBuffer staged = pendingWrites == null ? null : pendingWrites.get(offset);
        ByteBuffer sector = staged == null ? readBytes(offset, cpmFormat.sectorSize) : staged.duplicate();
        return sectorOps.toRecord(sector, position);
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
        long offset = cpmFormat.positionToOffset(position);
        if (pendingWrites != null && (pendingWrites.containsKey(offset) || offset + cpmFormat.sectorSize <= channel.size())
                && readRecord(position).equals(data)) return;
        int translatedSector = cpmFormat.sectorSkewTable[position.sector];
        ByteBuffer sector = sectorOps.toSector(data.duplicate(), position, translatedSector);
        if (pendingWrites == null) {
            writeBytes(offset, sector);
        } else {
            pendingWrites.put(offset, sector);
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

    /** Persists the staged sectors and restores their original contents if the write fails. */
    public void commit() throws IOException {
        if (pendingWrites == null || pendingWrites.isEmpty()) return;

        long originalSize = channel.size();
        Map<Long, ByteBuffer> originals = new LinkedHashMap<>();
        for (var entry : pendingWrites.entrySet()) {
            long offset = entry.getKey();
            int count = (int) Math.min(entry.getValue().remaining(), Math.max(0, originalSize - offset));
            if (count > 0) originals.put(offset, readBytes(offset, count));
        }
        try {
            for (var entry : pendingWrites.entrySet()) writeBytes(entry.getKey(), entry.getValue().duplicate());
            channel.force(true);
        } catch (IOException failure) {
            try {
                for (var entry : originals.entrySet()) writeBytes(entry.getKey(), entry.getValue());
                channel.truncate(originalSize);
                channel.force(true);
            } catch (IOException rollbackFailure) {
                var uncertain = new IOException("Disk write failed and could not be rolled back", failure);
                uncertain.addSuppressed(rollbackFailure);
                throw uncertain;
            }
            throw failure;
        }
        pendingWrites.clear();
    }

    private ByteBuffer readBytes(long offset, int count) throws IOException {
        ByteBuffer data = ByteBuffer.allocate(count);
        while (data.hasRemaining()) {
            if (channel.read(data, offset + data.position()) <= 0) {
                throw new IOException("Could not read disk image at byte " + offset);
            }
        }
        return data.flip();
    }

    private void writeBytes(long offset, ByteBuffer data) throws IOException {
        while (data.hasRemaining()) {
            int written = channel.write(data, offset);
            if (written <= 0) throw new IOException("Could not write disk image at byte " + offset);
            offset += written;
        }
    }

    @Override
    public void close() throws IOException {
        if (pendingWrites == null) channel.close();
    }
}
