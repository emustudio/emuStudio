/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.cmdline;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.io.cpmfs.Position;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static net.emustudio.emulib.io.cpmfs.CpmFormat.RECORD_SIZE;

/**
 * System tracks of a CP/M 2.2 boot disk, as the boot loader {@code mdbl.bin} loads them to memory from address 0.
 * <p>
 * The loader reads even sectors of a track first, then the odd ones. It starts at sector 8 of track 0, so the CCP is at
 * sector 0 of track 1.
 */
class SystemTracks {
    private static final int SECTORS_PER_TRACK = 32;
    private static final int TRACKS = 6;
    private static final int FIRST_RECORD = 4; // sector 8 is the fifth one read

    private static final int CCP_OFFSET = 0x0E00;
    private static final int BIOS_OFFSET = CCP_OFFSET + 0x1600;
    private static final int SIZE = 5 * SECTORS_PER_TRACK * RECORD_SIZE;

    private final byte[] content = new byte[SIZE];

    /**
     * @param boot boot sector (Intel HEX), which runs at address 0
     * @param cpm  binary file which starts with CCP and BDOS; the rest is ignored
     * @param bios BIOS (Intel HEX), which starts at its lowest address
     */
    SystemTracks(Path boot, Path cpm, Path bios) throws IOException {
        put(boot, IntelHEX.parse(boot), 0, 0, CCP_OFFSET);

        byte[] ccpAndBdos = Files.readAllBytes(cpm);
        System.arraycopy(ccpAndBdos, 0, content, CCP_OFFSET, Math.min(ccpAndBdos.length, BIOS_OFFSET - CCP_OFFSET));

        IntelHEX biosCode = IntelHEX.parse(bios);
        put(bios, biosCode, biosCode.findProgramLocation(), BIOS_OFFSET, SIZE);
    }

    private void put(Path file, IntelHEX hex, int origin, int start, int end) throws IOException {
        for (Map.Entry<Integer, Byte> entry : hex.getCode().entrySet()) {
            int offset = start + entry.getKey() - origin;
            if (offset >= end) {
                throw new IOException(String.format("%s does not fit in the system tracks: the maximum size is %d bytes",
                        file, end - start));
            }
            content[offset] = entry.getValue();
        }
    }

    static void checkFormat(CpmFormat format) {
        if (format.dpb.driveSpt != SECTORS_PER_TRACK || format.dpb.spt != SECTORS_PER_TRACK || format.dpb.ofs < TRACKS) {
            throw new IllegalArgumentException(String.format(
                    "Format %s cannot hold the system: it needs %d sectors per track and at least %d system tracks",
                    format.id, SECTORS_PER_TRACK, TRACKS));
        }
    }

    void write(DriveIO driveIO) throws IOException {
        int[] logicalSectors = new int[SECTORS_PER_TRACK];
        for (int logical = 0; logical < SECTORS_PER_TRACK; logical++) {
            logicalSectors[driveIO.cpmFormat.sectorSkewTable[logical]] = logical;
        }

        Position position = driveIO.cpmFormat.blockToPosition(0);
        for (int offset = 0; offset < SIZE; offset += RECORD_SIZE) {
            int record = FIRST_RECORD + offset / RECORD_SIZE;
            int index = record % SECTORS_PER_TRACK;
            int half = SECTORS_PER_TRACK / 2;
            int sector = index < half ? 2 * index : 2 * (index - half) + 1;

            position.track = record / SECTORS_PER_TRACK;
            position.sector = logicalSectors[sector];
            driveIO.writeRecord(position, ByteBuffer.wrap(Arrays.copyOfRange(content, offset, offset + RECORD_SIZE)));
        }
    }
}
