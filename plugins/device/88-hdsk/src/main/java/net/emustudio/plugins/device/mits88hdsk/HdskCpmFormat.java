/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DateFormat;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DiskParameterBlock;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.Position;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.SectorOps;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class HdskCpmFormat {
    private static final SectorOps RAW_RECORDS = new SectorOps() {
        @Override
        public ByteBuffer toSector(ByteBuffer record, Position position) {
            if (record.remaining() == CpmFormat.RECORD_SIZE) return record;
            ByteBuffer sector = ByteBuffer.allocate(CpmFormat.RECORD_SIZE);
            sector.put(record);
            while (sector.hasRemaining()) sector.put((byte) 0x1A);
            return sector.flip();
        }

        @Override
        public ByteBuffer toRecord(ByteBuffer sector, Position position) {
            return sector;
        }
    };
    static final CpmFormat SIMH = new CpmFormat("SIMH CP/M 2.2 (8 MiB)",
            DiskParameterBlock.fromBSH(32, 32, 5, 2041, 1023, 0xFF, 0, 6),
            CpmFormat.RECORD_SIZE, null, List.of(), RAW_RECORDS, false, DateFormat.NOT_USED);
    // Douglas's BIOS skews each side separately. Each 256-byte sector holds two CP/M records.
    private static final int RECORDS_PER_SIDE = 2 * Platter.SECTORS;
    private static final List<Integer> MITS_SKEW = IntStream.range(0, 2 * RECORDS_PER_SIDE)
            .map(record -> (record / RECORDS_PER_SIDE) * RECORDS_PER_SIDE
                    + ((record % RECORDS_PER_SIDE) / 2 * 7 % Platter.SECTORS) * 2 + record % 2)
            .boxed().collect(Collectors.toList());
    static final CpmFormat MITS = new CpmFormat("MITS CP/M 2.2",
            DiskParameterBlock.fromBSH(96, 96, 5, 1214, 255, 0xC0, 0, 1),
            CpmFormat.RECORD_SIZE, null, MITS_SKEW, RAW_RECORDS, false, DateFormat.NOT_USED);

    private HdskCpmFormat() {
    }

    static boolean supportsSimhGeometry(int sectorSize, int sectorsPerTrack) {
        return sectorSize == HardDisk.DEFAULT_SECTOR_SIZE && sectorsPerTrack == HardDisk.DEFAULT_SECTORS_PER_TRACK;
    }
}
