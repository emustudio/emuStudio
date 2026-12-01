/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.Position;

import java.nio.ByteBuffer;

import static net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat.RECORD_SIZE;

/**
 * Altair 5.25" floppy disk format used by the
 * <a href="https://deramp.com/downloads/altair/software/minidisk/CPM%202.2/BIOS.ASM">DeRamp CP/M 2.2 BIOS</a>.
 * <p>
 * Tracks 0-3 store the payload at offsets 3-130, the stop byte at 131, and the checksum at 132.
 * <p>
 * Tracks 4-34 store the sector number at offset 1, the checksum at 4, the payload at 7-134,
 * and the stop byte at 135. Both layouts store the track number with the sync bit set at offset 0.
 */
public class AltairMinidiskDeramp implements SectorOps {
    public static final int SECTOR_SIZE = 137;
    public static final SectorOps INSTANCE = new AltairMinidiskDeramp();

    private static final int FIRST_DATA_TRACK = 4;
    private static final int SYSTEM_RECORD_OFFSET = 3;
    private static final int DATA_RECORD_OFFSET = 7;

    @Override
    public ByteBuffer toSector(ByteBuffer record, Position position) {
        return toSector(record, position, position.sector);
    }

    @Override
    public ByteBuffer toSector(ByteBuffer record, Position position, int physicalSector) {
        record.limit(RECORD_SIZE);
        record.position(0);

        int checksum = 0;
        int count = record.remaining();
        for (int i = 0; i < count; i++) {
            checksum = (checksum + record.get()) & 0xFF;
        }
        record.flip();

        ByteBuffer sector = ByteBuffer.allocate(SECTOR_SIZE);
        sector.put((byte) (position.track | 0x80));

        if (position.track < FIRST_DATA_TRACK) {
            sector.put((byte) 0);
            sector.put((byte) 1);

            sector.put(record);
            sector.put((byte) 0xFF);
            sector.put((byte) checksum);
        } else {
            sector.put((byte) physicalSector);
            sector.put(4, (byte) checksum);
            sector.position(DATA_RECORD_OFFSET);
            sector.put(record);
            sector.put((byte) 0xFF);
        }

        record.position(0);
        sector.position(0);
        sector.limit(sector.capacity());
        return sector;
    }

    @Override
    public ByteBuffer toRecord(ByteBuffer sector, Position position) {
        byte[] record = new byte[RECORD_SIZE];

        sector.position(position.track < FIRST_DATA_TRACK ? SYSTEM_RECORD_OFFSET : DATA_RECORD_OFFSET);
        sector.get(record);
        sector.position(0);
        return ByteBuffer.wrap(record);
    }
}
