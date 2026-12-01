/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.Position;

import java.nio.ByteBuffer;

import static net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat.RECORD_SIZE;

/**
 * Altair 8" floppy layout used by the
 * <a href="https://deramp.com/downloads/altair/software/8_inch_floppy/CPM/CPM%203.0/BIOS.ASM">DeRamp CP/M 3 BIOS</a>.
 * Tracks 0–5 use the system header and store records from offset 3.
 * Tracks 6–76 add physical skew and store records from offset 7.
 */
public class Altair8deramp implements SectorOps {
    public static final int SECTOR_SIZE = 137;
    public static final SectorOps INSTANCE = new Altair8deramp();

    private static final int FIRST_DATA_TRACK = 6;
    private static final int SYSTEM_RECORD_OFFSET = 3;
    private static final int DATA_RECORD_OFFSET = 7;

    @Override
    public int physicalSector(int track, int translatedSector) {
        return track < FIRST_DATA_TRACK ? translatedSector : (translatedSector * 17) % 32;
    }

    @Override
    public ByteBuffer toSector(ByteBuffer record, Position position) {
        return toSector(record, position, position.sector);
    }

    @Override
    public ByteBuffer toSector(ByteBuffer record, Position position, int translatedSector) {
        int dataOffset = recordOffset(position.track);
        ByteBuffer sector = ByteBuffer.allocate(SECTOR_SIZE);
        sector.duplicate().position(dataOffset).limit(dataOffset + RECORD_SIZE).put(record.duplicate());

        int checksum = 0;
        for (int i = 0; i < RECORD_SIZE; i++) {
            checksum += sector.get(dataOffset + i);
        }

        sector.put(0, (byte) (position.track | 0x80));
        sector.put(dataOffset + RECORD_SIZE, (byte) 0xFF);
        if (position.track < FIRST_DATA_TRACK) {
            sector.put(2, (byte) 1);
            sector.put(132, (byte) checksum);
        } else {
            sector.put(1, (byte) translatedSector);
            sector.put(4, (byte) checksum);
        }
        return sector;
    }

    @Override
    public ByteBuffer toRecord(ByteBuffer sector, Position position) {
        byte[] record = new byte[RECORD_SIZE];
        sector.duplicate().position(recordOffset(position.track)).get(record);
        return ByteBuffer.wrap(record);
    }

    private static int recordOffset(int track) {
        return track < FIRST_DATA_TRACK ? SYSTEM_RECORD_OFFSET : DATA_RECORD_OFFSET;
    }
}
