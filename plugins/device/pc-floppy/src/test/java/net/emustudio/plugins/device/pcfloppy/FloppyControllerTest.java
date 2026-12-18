/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class FloppyControllerTest {
    private static final int READ = 0x46, WRITE = 0x45, READ_DELETED = 0x4c, READ_TRACK = 0x42, READ_ID = 0x4a,
            FORMAT = 0x4d;
    private static final int MT = 0x80, SK = 0x20;
    // Drive A: motor, DMA and interrupts enabled, controller out of reset.
    private static final int DOR = 0x1c;

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private final DiskDrive[] drives = new DiskDrive[FloppyContext.DRIVE_COUNT];
    private final Capture<byte[]> dmaBuffer = newCapture();
    private final Capture<Boolean> toMemory = newCapture();
    private FloppyController controller;
    private int interrupts;

    @After
    public void closeDrives() {
        for (DiskDrive drive : drives) if (drive != null) drive.close();
    }

    /**
     * Controller with drive A: holding an image whose sectors are filled with their image index plus one.
     */
    private void attach(DiskGeometry geometry, boolean readOnly) throws Exception {
        Arrays.setAll(drives, i -> new DiskDrive(PluginSettings.UNAVAILABLE, i));
        if (geometry != null) {
            byte[] image = new byte[geometry.sectors * SECTOR_BYTES];
            for (int sector = 0; sector < geometry.sectors; sector++) {
                Arrays.fill(image, sector * SECTOR_BYTES, (sector + 1) * SECTOR_BYTES, (byte) (sector + 1));
            }
            drives[0].selectMedia(Files.write(temp.newFile().toPath(), image), geometry, readOnly);
        }
        DmaContext dma = createNiceMock(DmaContext.class);
        expect(dma.transfer(eq(2), anyObject(), capture(dmaBuffer), captureBoolean(toMemory), anyObject()))
                .andReturn(true).anyTimes();
        PicContext pic = createNiceMock(PicContext.class);
        pic.raise(6);
        expectLastCall().andAnswer(() -> {
            interrupts++;
            return null;
        }).anyTimes();
        replay(dma, pic);

        controller = new FloppyController(drives);
        controller.attach(dma, pic, null, 6, 2);
        controller.writeData(0x3f2, DOR);
        for (int unit = 0; unit < drives.length; unit++) {
            command(controller, 8);
            controller.readData(0x3f5);
            controller.readData(0x3f5);
        }
    }

    private static int sectorAt(byte[] buffer, int offset) {
        return (buffer[offset] & 0xff) - 1;
    }

    private void seek(int cylinder) {
        command(controller, 15, 0, cylinder);
        command(controller, 8);
        controller.readData(0x3f5);
        controller.readData(0x3f5);
    }

    private byte[] readSector(int imageSector) throws Exception {
        byte[] data = new byte[SECTOR_BYTES];
        drives[0].read(drives[0].generation(), imageSector, data);
        return data;
    }

    private static void command(FloppyController controller, int... bytes) {
        for (int value : bytes) controller.writeData(0x3f5, value);
    }

    private static int[] result(FloppyController controller) {
        int[] bytes = new int[7];
        Arrays.setAll(bytes, i -> controller.readData(0x3f5));
        return bytes;
    }

    @Test
    public void allFourDrivesHaveIndependentPositionsAndMedia() throws Exception {
        DiskGeometry geometry = DiskGeometry.FLOPPY_180;
        DiskDrive[] drives = new DiskDrive[FloppyContext.DRIVE_COUNT];
        Arrays.setAll(drives, i -> new DiskDrive(PluginSettings.UNAVAILABLE, i));
        FloppyController controller = new FloppyController(drives);
        try {
            for (int unit = 0; unit < drives.length; unit++) {
                drives[unit].initialize();
                byte[] image = new byte[geometry.sectors * SECTOR_BYTES];
                Arrays.fill(image, (byte) (0x10 + unit));
                drives[unit].selectMedia(Files.write(temp.newFile().toPath(), image), geometry, false);
            }

            controller.writeData(0x3f2, 4);
            for (int unit = 0; unit < drives.length; unit++) {
                command(controller, 8);
                assertEquals(0xc0 | unit, controller.readData(0x3f5).intValue());
                assertEquals(0, controller.readData(0x3f5).intValue());
            }
            command(controller, 3, 0, 1); // Specify non-DMA transfers.

            for (int unit = 0; unit < drives.length; unit++) {
                controller.writeData(0x3f2, 4 | unit | (0x10 << unit));
                command(controller, 15, unit, unit + 1);
                command(controller, 8);
                assertEquals(0x20 | unit, controller.readData(0x3f5).intValue());
                assertEquals(unit + 1, controller.readData(0x3f5).intValue());
                assertTrue(controller.snapshot(unit).motorOn(unit));
            }

            for (int unit = 0; unit < drives.length; unit++) {
                assertEquals(unit + 1, controller.snapshot(unit).cylinder);
                controller.writeData(0x3f2, 4 | unit | (0x10 << unit));
                command(controller, 0x46, unit, unit + 1, 0, 1, 2, 1, 0x2a, 0xff);
                for (int i = 0; i < SECTOR_BYTES; i++) assertEquals(0x10 + unit, controller.readData(0x3f5).intValue());
                // No terminal count in non-DMA mode, so the command runs into EOT.
                assertArrayEquals(new int[]{0x40 | unit, 0x80, 0, unit + 1, 0, 1, 2}, result(controller));
            }

            command(controller, 0x45, 3, 4, 0, 1, 2, 1, 0x2a, 0xff);
            for (int i = 0; i < SECTOR_BYTES; i++) controller.writeData(0x3f5, 0x99);
            assertArrayEquals(new int[]{0x43, 0x80, 0, 4, 0, 1, 2}, result(controller));
            byte[] written = new byte[SECTOR_BYTES];
            drives[3].read(drives[3].generation(), 4 * geometry.sectorsPerTrack, written);
            assertEquals(0x99, written[0] & 0xff);
            drives[0].read(drives[0].generation(), 4 * geometry.sectorsPerTrack, written);
            assertEquals(0x10, written[0] & 0xff);
        } finally {
            for (DiskDrive drive : drives) drive.close();
        }
    }

    @Test
    public void terminalCountReportsTheNextSector() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ, 0, 0, 0, 1, 2, 9, 0x2a, 0xff);
        assertTrue(toMemory.getValue());
        assertEquals(9 * SECTOR_BYTES, dmaBuffer.getValue().length);
        assertEquals(0, sectorAt(dmaBuffer.getValue(), 0));
        assertEquals(8, sectorAt(dmaBuffer.getValue(), 8 * SECTOR_BYTES));
        assertEquals(0x10, controller.readData(0x3f4).intValue());
        controller.transferCompleted(SECTOR_BYTES, true);

        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 2, 2}, result(controller));
        assertEquals("Sector 1 was the last one transferred", 1, controller.snapshot(0).sector);
    }

    @Test
    public void terminalCountOnTheLastSectorOfTheTrackReportsTheNextCylinder() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ, 0, 0, 0, 8, 2, 9, 0x2a, 0xff);
        controller.transferCompleted(2 * SECTOR_BYTES, true);

        assertArrayEquals(new int[]{0, 0, 0, 1, 0, 1, 2}, result(controller));
    }

    @Test
    public void readingPastEotWithoutTerminalCountEndsWithEndOfCylinder() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ, 0, 0, 0, 1, 2, 2, 0x2a, 0xff);
        assertEquals(2 * SECTOR_BYTES, dmaBuffer.getValue().length);
        controller.transferCompleted(2 * SECTOR_BYTES, false);

        assertArrayEquals(new int[]{0x40, 0x80, 0, 0, 0, 2, 2}, result(controller));
    }

    @Test
    public void multiTrackContinuesOnSideOne() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, MT | READ, 0, 0, 0, 9, 2, 9, 0x2a, 0xff);
        byte[] buffer = dmaBuffer.getValue();
        assertEquals(10 * SECTOR_BYTES, buffer.length);
        assertEquals(8, sectorAt(buffer, 0));
        assertEquals("Cylinder 0, head 1, sector 1", 9, sectorAt(buffer, SECTOR_BYTES));
        controller.transferCompleted(buffer.length, false);
        assertArrayEquals(new int[]{0x44, 0x80, 0, 0, 0, 1, 2}, result(controller));

        command(controller, MT | READ, 0, 0, 0, 9, 2, 9, 0x2a, 0xff);
        controller.transferCompleted(SECTOR_BYTES, true);
        assertArrayEquals(new int[]{0, 0, 0, 0, 1, 1, 2}, result(controller));

        command(controller, MT | READ, 0, 0, 0, 9, 2, 9, 0x2a, 0xff);
        controller.transferCompleted(2 * SECTOR_BYTES, true);
        assertArrayEquals(new int[]{4, 0, 0, 0, 1, 2, 2}, result(controller));
    }

    @Test
    public void multiTrackOnSideOneEndsAtTheNextCylinder() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, MT | READ, 4, 0, 1, 9, 2, 9, 0x2a, 0xff);
        assertEquals(SECTOR_BYTES, dmaBuffer.getValue().length);
        assertEquals(17, sectorAt(dmaBuffer.getValue(), 0));
        controller.transferCompleted(SECTOR_BYTES, true);

        assertArrayEquals(new int[]{4, 0, 0, 1, 0, 1, 2}, result(controller));
    }

    @Test
    public void sectorsAfterEotAreReadUntilTheNextIsNotFound() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ, 0, 0, 0, 8, 2, 2, 0x2a, 0xff);
        assertEquals(2 * SECTOR_BYTES, dmaBuffer.getValue().length);
        controller.transferCompleted(2 * SECTOR_BYTES, false);
        assertArrayEquals(new int[]{0x40, 4, 0, 0, 0, 10, 2}, result(controller));

        command(controller, READ, 0, 0, 0, 8, 2, 2, 0x2a, 0xff);
        controller.transferCompleted(2 * SECTOR_BYTES, true);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 10, 2}, result(controller));
    }

    @Test
    public void physicalHeadComesFromTheHeadSelectBit() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ, 4, 0, 1, 3, 2, 3, 0x2a, 0xff);
        assertEquals("Cylinder 0, head 1, sector 3", 11, sectorAt(dmaBuffer.getValue(), 0));
        controller.transferCompleted(SECTOR_BYTES, true);
        assertArrayEquals(new int[]{4, 0, 0, 1, 1, 1, 2}, result(controller));

        dmaBuffer.reset();
        command(controller, READ, 4, 0, 0, 3, 2, 3, 0x2a, 0xff);
        assertFalse("Head 1 holds no sector with H = 0", dmaBuffer.hasCaptured());
        assertArrayEquals(new int[]{0x44, 4, 0, 0, 0, 3, 2}, result(controller));
    }

    @Test
    public void wrongCylinderAndMissingSideAreReported() throws Exception {
        attach(DiskGeometry.FLOPPY_180, true);

        command(controller, READ, 0, 1, 0, 1, 2, 9, 0x2a, 0xff);
        assertArrayEquals(new int[]{0x40, 4, 0x10, 1, 0, 1, 2}, result(controller));

        command(controller, READ, 0, 0, 0, 1, 3, 9, 0x2a, 0xff);
        assertArrayEquals(new int[]{0x40, 4, 0, 0, 0, 1, 3}, result(controller));

        command(controller, READ, 4, 0, 1, 1, 2, 9, 0x2a, 0xff);
        assertArrayEquals("A single-sided disk has no ID fields on head 1",
                new int[]{0x44, 5, 0, 0, 1, 1, 2}, result(controller));
        assertFalse(dmaBuffer.hasCaptured());
    }

    @Test
    public void terminalCountInsideASectorFillsTheRestWithZeros() throws Exception {
        attach(DiskGeometry.FLOPPY_360, false);

        command(controller, WRITE, 0, 0, 0, 1, 2, 9, 0x2a, 0xff);
        assertFalse(toMemory.getValue());
        Arrays.fill(dmaBuffer.getValue(), 0, 700, (byte) 0x55);
        controller.transferCompleted(700, true);

        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 3, 2}, result(controller));
        byte[] sector = readSector(0);
        for (byte value : sector) assertEquals(0x55, value);
        sector = readSector(1);
        for (int i = 0; i < SECTOR_BYTES; i++) assertEquals(i < 700 - SECTOR_BYTES ? 0x55 : 0, sector[i]);
        assertEquals("Sector 3 is not written", 3, readSector(2)[0]);
    }

    @Test
    public void writeProtectionIsCheckedBeforeTheSectorSearch() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, WRITE, 0, 5, 0, 1, 2, 9, 0x2a, 0xff);

        assertArrayEquals(new int[]{0x40, 2, 0, 5, 0, 1, 2}, result(controller));
        assertFalse(dmaBuffer.hasCaptured());
    }

    @Test
    public void emptyDriveIsReadyAndHangsMediaCommandsUntilReset() throws Exception {
        attach(null, false);

        command(controller, 4, 0);
        assertEquals("Ready, track 0", 0x30, controller.readData(0x3f5).intValue());

        int before = interrupts;
        command(controller, READ, 0, 0, 0, 1, 2, 9, 0x2a, 0xff);
        assertEquals(0x10, controller.readData(0x3f4).intValue());
        command(controller, 8);
        assertEquals(0xff, controller.readData(0x3f5).intValue());
        assertEquals(before, interrupts);
        assertFalse(dmaBuffer.hasCaptured());

        controller.writeData(0x3f2, 0);
        controller.writeData(0x3f2, DOR);
        assertEquals(0x80, controller.readData(0x3f4).intValue());
    }

    @Test
    public void readDeletedDataStopsAtTheFirstNormalSector() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ_DELETED, 0, 0, 0, 4, 2, 9, 0x2a, 0xff);
        assertEquals(SECTOR_BYTES, dmaBuffer.getValue().length);
        assertEquals(3, sectorAt(dmaBuffer.getValue(), 0));
        controller.transferCompleted(SECTOR_BYTES, false);
        assertArrayEquals(new int[]{0, 0, 0x40, 0, 0, 4, 2}, result(controller));

        dmaBuffer.reset();
        command(controller, SK | READ_DELETED, 0, 0, 0, 4, 2, 9, 0x2a, 0xff);
        assertFalse("Skipped sectors transfer no data", dmaBuffer.hasCaptured());
        assertArrayEquals(new int[]{0x40, 0x80, 0x40, 0, 0, 9, 2}, result(controller));
    }

    @Test
    public void readTrackStartsAtTheIndexHole() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);
        seek(1);

        command(controller, READ_TRACK, 4, 1, 1, 5, 2, 11, 0x2a, 0xff);
        byte[] buffer = dmaBuffer.getValue();
        assertEquals(11 * SECTOR_BYTES, buffer.length);
        assertEquals("Cylinder 1, head 1, sector 1", 27, sectorAt(buffer, 0));
        assertEquals(35, sectorAt(buffer, 8 * SECTOR_BYTES));
        assertEquals("Second revolution", 27, sectorAt(buffer, 9 * SECTOR_BYTES));
        controller.transferCompleted(buffer.length, false);
        assertArrayEquals(new int[]{0x44, 0x80, 0, 1, 1, 5, 2}, result(controller));

        command(controller, READ_TRACK, 4, 1, 1, 5, 1, 2, 0x2a, 0xff);
        assertEquals("N = 1 reads 256 bytes of each sector", 512, dmaBuffer.getValue().length);
        assertEquals(28, sectorAt(dmaBuffer.getValue(), 256));
        controller.transferCompleted(256, true);
        assertArrayEquals("No ID field matched N = 1", new int[]{4, 4, 0, 1, 1, 5, 1}, result(controller));

        command(controller, READ_TRACK, 4, 1, 1, 5, 2, 27, 0x2a, 0xff);
        buffer = dmaBuffer.getValue();
        assertEquals("Index holes don't end a readable track", 27 * SECTOR_BYTES, buffer.length);
        assertEquals("Third revolution", 27, sectorAt(buffer, 18 * SECTOR_BYTES));
        assertEquals(35, sectorAt(buffer, 26 * SECTOR_BYTES));
        controller.transferCompleted(buffer.length, false);
        assertArrayEquals(new int[]{0x44, 0x80, 0, 1, 1, 5, 2}, result(controller));

        command(controller, READ_TRACK, 4, 1, 1, 1, 2, 0, 0x2a, 0xff);
        assertEquals("The sector count wraps after 255", 256 * SECTOR_BYTES, dmaBuffer.getValue().length);
        controller.transferCompleted(256 * SECTOR_BYTES, false);
        assertArrayEquals(new int[]{0x44, 0x80, 0, 1, 1, 1, 2}, result(controller));
    }

    @Test
    public void formatTrackReportsTheSectorAfterTheLastId() throws Exception {
        attach(DiskGeometry.FLOPPY_360, false);
        seek(1);

        command(controller, FORMAT, 4, 2, 9, 0x50, 0xe5);
        assertFalse(toMemory.getValue());
        byte[] ids = dmaBuffer.getValue();
        assertEquals(9 * 4, ids.length);
        int[] interleave = {1, 3, 5, 7, 9, 2, 4, 6, 8};
        for (int i = 0; i < interleave.length; i++) {
            ids[4 * i] = 1;
            ids[4 * i + 1] = 1;
            ids[4 * i + 2] = (byte) interleave[i];
            ids[4 * i + 3] = 2;
        }
        controller.transferCompleted(ids.length, true);

        assertArrayEquals(new int[]{4, 0, 0, 1, 1, 9, 2}, result(controller));
        for (int sector = 27; sector < 36; sector++) {
            for (byte value : readSector(sector)) assertEquals((byte) 0xe5, value);
        }
        assertEquals("Head 0 keeps its data", 19, readSector(18)[0]);
    }

    @Test
    public void multiTrackWriteSkipsTheSectorsAfterEot() throws Exception {
        attach(DiskGeometry.FLOPPY_360, false);

        command(controller, MT | WRITE, 0, 0, 0, 8, 2, 8, 0x2a, 0xff);
        byte[] buffer = dmaBuffer.getValue();
        assertEquals(9 * SECTOR_BYTES, buffer.length);
        for (int i = 0; i < 9; i++) Arrays.fill(buffer, i * SECTOR_BYTES, (i + 1) * SECTOR_BYTES, (byte) (0x80 + i));
        controller.transferCompleted(buffer.length, false);

        assertArrayEquals(new int[]{0x44, 0x80, 0, 0, 0, 1, 2}, result(controller));
        assertEquals(0x80, readSector(7)[0] & 0xff);
        assertEquals("Head 0, sector 9 lies after EOT", 9, readSector(8)[0]);
        for (int sector = 1; sector <= 8; sector++) {
            assertEquals("Head 1, sector " + sector, 0x80 + sector, readSector(8 + sector)[0] & 0xff);
        }
        assertEquals(18, readSector(17)[0]);
    }

    @Test
    public void readIdReportsTheNextSectorUnderTheHead() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);

        command(controller, READ_ID, 0);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 1, 2}, result(controller));
        command(controller, READ_ID, 0);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 2, 2}, result(controller));

        command(controller, READ, 0, 0, 0, 9, 2, 9, 0x2a, 0xff);
        controller.transferCompleted(SECTOR_BYTES, true);
        result(controller);
        command(controller, READ_ID, 4);
        assertArrayEquals(new int[]{4, 0, 0, 0, 1, 1, 2}, result(controller));

        seek(40);
        command(controller, READ_ID, 0);
        assertArrayEquals(new int[]{0x40, 5, 0, 40, 0, 1, 2}, result(controller));
    }

    @Test
    public void nonDmaModeInterruptsForEveryByte() throws Exception {
        attach(DiskGeometry.FLOPPY_360, true);
        command(controller, 3, 0, 1);

        int before = interrupts;
        command(controller, READ, 0, 0, 0, 9, 2, 9, 0x2a, 0xff);
        assertEquals("Execution phase starts", before + 1, interrupts);
        assertEquals(0xf0, controller.readData(0x3f4).intValue());
        for (int i = 0; i < SECTOR_BYTES; i++) assertEquals(9, controller.readData(0x3f5).intValue());

        assertEquals("One per byte after the first, then the result phase", before + SECTOR_BYTES + 1, interrupts);
        assertArrayEquals(new int[]{0x40, 0x80, 0, 0, 0, 9, 2}, result(controller));
    }
}
