/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.Altair8deramp;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.Altair8mits;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.AltairMinidiskDeramp;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.sectorops.SectorOps;
import org.junit.Test;

import java.nio.ByteBuffer;

import static net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat.RECORD_SIZE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class SectorOpsTest {

    private ByteBuffer makeRecord() {
        ByteBuffer record = ByteBuffer.allocate(RECORD_SIZE);
        for (int i = 0; i < RECORD_SIZE; i++) {
            record.put((byte) (i & 0xFF));
        }
        record.flip();
        return record;
    }

    private void assertRoundTrip(SectorOps ops, int track, int sector) {
        ByteBuffer record = makeRecord();
        Position pos = new Position(track, sector);
        ByteBuffer sectorBuf = ops.toSector(record, pos);
        ByteBuffer recovered = ops.toRecord(sectorBuf, pos);
        assertEquals(RECORD_SIZE, recovered.remaining());
        for (int i = 0; i < RECORD_SIZE; i++) {
            assertEquals("byte at " + i, i & 0xFF, recovered.get() & 0xFF);
        }
    }

    // ----- Altair8deramp -----

    @Test
    public void testAltair8derampSystemTrackRoundTrip() {
        assertRoundTrip(Altair8deramp.INSTANCE, 3, 5);
    }

    @Test
    public void testAltair8derampDataTrackRoundTrip() {
        assertRoundTrip(Altair8deramp.INSTANCE, 10, 7);
    }

    @Test
    public void testAltair8derampSystemTrackPrefix() {
        ByteBuffer record = makeRecord();
        Position pos = new Position(5, 0);
        ByteBuffer sector = Altair8deramp.INSTANCE.toSector(record, pos);
        assertEquals(0x85, sector.get(0) & 0xFF);
        assertEquals(0, sector.get(1));
        assertEquals(1, sector.get(2));
        assertEquals(127, sector.get(130));
        assertEquals(0xFF, sector.get(131) & 0xFF);
        assertEquals(0xC0, sector.get(132) & 0xFF);
    }

    @Test
    public void testAltair8derampDataTrackPrefix() {
        ByteBuffer record = makeRecord();
        Position pos = new Position(6, 17);
        ByteBuffer sector = Altair8deramp.INSTANCE.toSector(record, pos, 9);
        assertEquals(0x86, sector.get(0) & 0xFF);
        assertEquals(9, sector.get(1));
        assertEquals(0xC0, sector.get(4) & 0xFF);
        assertEquals(127, sector.get(134));
        assertEquals(0xFF, sector.get(135) & 0xFF);
    }

    // ----- Altair8mits -----

    @Test
    public void testAltair8mitsRoundTrip() {
        assertRoundTrip(Altair8mits.INSTANCE, 10, 3);
    }

    @Test
    public void testAltair8mitsTrackAndSectorInSector() {
        ByteBuffer record = makeRecord();
        Position pos = new Position(15, 4);
        ByteBuffer sector = Altair8mits.INSTANCE.toSector(record, pos);
        assertEquals((byte) (15 | 0x80), sector.get(0));
        assertEquals((byte) ((4 * 17) % 32), sector.get(1));
    }

    // ----- AltairMinidiskDeramp -----

    @Test
    public void testAltairMinidiskDerampSystemSectorLayout() {
        Position position = new Position(3, 0);
        ByteBuffer sector = ByteBuffer.allocate(137);
        sector.put(0, (byte) 0x83);
        sector.put(2, (byte) 1);
        sector.position(3);
        sector.put(makeRecord());
        sector.put(131, (byte) 0xFF);
        sector.put(132, (byte) 0xC0);
        sector.rewind();

        assertEquals(makeRecord(), AltairMinidiskDeramp.INSTANCE.toRecord(sector, position));
        assertEquals(sector, AltairMinidiskDeramp.INSTANCE.toSector(makeRecord(), position));
    }

    @Test
    public void testAltairMinidiskDerampDataSectorLayout() {
        Position position = new Position(4, 2);
        ByteBuffer sector = ByteBuffer.allocate(137);
        sector.put(0, (byte) 0x84);
        sector.put(1, (byte) 4);
        sector.put(4, (byte) 0xC0);
        sector.position(7);
        sector.put(makeRecord());
        sector.put(135, (byte) 0xFF);
        sector.rewind();

        assertEquals(makeRecord(), AltairMinidiskDeramp.INSTANCE.toRecord(sector, position));
        assertEquals(sector, AltairMinidiskDeramp.INSTANCE.toSector(makeRecord(), position, 4));
    }

    // ----- DUMMY -----

    @Test
    public void testDummySectorOpsPassThrough() {
        ByteBuffer record = makeRecord();
        Position pos = new Position(0, 0);
        assertSame(record, SectorOps.DUMMY.toSector(record, pos));
        assertSame(record, SectorOps.DUMMY.toRecord(record, pos));
    }

    // ----- fromString -----

    @Test
    public void testFromStringAltairFloppyMits() {
        assertSame(Altair8mits.INSTANCE, SectorOps.fromString("altair-floppy-mits"));
    }

    @Test
    public void testFromStringAltairFloppyDeramp() {
        assertSame(Altair8deramp.INSTANCE, SectorOps.fromString("altair-floppy-deramp"));
    }

    @Test
    public void testFromStringAltairMinidiskDeramp() {
        assertSame(AltairMinidiskDeramp.INSTANCE, SectorOps.fromString("altair-minidisk-deramp"));
    }

    @Test
    public void testFromStringUnknownReturnsDummy() {
        assertSame(SectorOps.DUMMY, SectorOps.fromString("unknown-ops"));
    }
}

