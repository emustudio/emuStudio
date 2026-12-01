/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.Position;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Special sector operations performed by the CP/M BIOS.
 */
public interface SectorOps {
    SectorOps DUMMY = new SectorOps() {
        @Override
        public ByteBuffer toSector(ByteBuffer record, Position position) {
            return record;
        }

        @Override
        public ByteBuffer toRecord(ByteBuffer sector, Position position) {
            return sector;
        }
    };

    static SectorOps fromString(String name) {
        switch (name.toLowerCase(Locale.ENGLISH)) {
            case "altair-floppy-mits":
                return Altair8mits.INSTANCE;
            case "altair-floppy-deramp":
                return Altair8deramp.INSTANCE;
            case "altair-minidisk-deramp":
                return AltairMinidiskDeramp.INSTANCE;
            default:
                return DUMMY;
        }

    }

    /**
     * Converts record of max RECORD_SIZE bytes to raw sector.
     * the record size might be less than RECORD_SIZE.
     *
     * @param record   CP/M record
     * @param position position
     * @return raw sector with correct length
     */
    ByteBuffer toSector(ByteBuffer record, Position position);

    /**
     * Converts a record to a raw sector with the translated sector number available for its header.
     *
     * @param record         CP/M record
     * @param position       logical position
     * @param physicalSector zero-based sector number after translation
     * @return raw sector with correct length
     */
    default ByteBuffer toSector(ByteBuffer record, Position position, int physicalSector) {
        return toSector(record, position);
    }

    /**
     * Converts sector of sectorSize to RECORD_SIZE record.
     *
     * @param sector   sector
     * @param position position
     * @return record
     */
    ByteBuffer toRecord(ByteBuffer sector, Position position);
}
