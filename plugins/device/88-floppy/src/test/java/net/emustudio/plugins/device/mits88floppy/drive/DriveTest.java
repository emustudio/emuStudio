/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.Assert.*;

public class DriveTest {
    private final static int SECTOR_SIZE = 2;
    private final static int SECTORS_PER_TRACK = 2;
    private final static int TRACKS_COUNT = 2;
    private final static int IMAGE_SIZE = SECTOR_SIZE * SECTORS_PER_TRACK * TRACKS_COUNT;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private Path image;
    private Drive drive;

    @Before
    public void setUp() throws Exception {
        image = folder.newFile().toPath();
        byte[] content = new byte[IMAGE_SIZE];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        Files.write(image, content);
        drive = new Drive(0, ControllerType.DCDD, SECTOR_SIZE, SECTORS_PER_TRACK);
    }

    @Test
    public void testInitialDriveParameters() {
        DriveParameters params = drive.getParameters();
        assertEquals(0, params.sector);
        assertEquals(0, params.sectorOffset);
        assertEquals(0, params.track);
        assertEquals(0xE7, params.port1status);
        assertEquals(0xC1, params.port2status);
        assertFalse(drive.isMounted());
        assertEquals('A', drive.getLetter());
    }

    @Test
    public void testMountValidImage() throws IOException {
        drive.mount(image);
        assertTrue(drive.isMounted());
        assertFalse(drive.isReadOnly());
        assertEquals(image, drive.getImage().orElseThrow());
    }

    @Test(expected = NullPointerException.class)
    public void testMountImageNullArgument() throws IOException {
        drive.mount(null);
    }

    @Test(expected = IOException.class)
    public void testMountMissingImageFails() throws IOException {
        drive.mount(folder.getRoot().toPath().resolve("missing.dsk"));
    }

    @Test
    public void testFailedMountKeepsPreviousImage() throws IOException {
        drive.mount(image);
        try {
            drive.mount(folder.getRoot().toPath());
            fail("A directory cannot be mounted");
        } catch (IOException expected) {
            assertEquals(image, drive.getImage().orElseThrow());
        }
    }

    @Test
    public void testUnmountWithoutMountHasNoEffect() {
        drive.umount();
        assertFalse(drive.isMounted());
    }

    @Test
    public void testUnmountSelectedDriveDeselects() throws IOException {
        drive.mount(image);
        drive.select();

        drive.umount();
        assertFalse(drive.isSelected());
        assertFalse(drive.isMounted());
        assertEquals(0xE7, drive.getPort1status() & 0xFF);
    }

    @Test
    public void testDriveParametersAfterSelect() throws Exception {
        drive.mount(image);
        assertTrue(drive.select());

        DriveParameters params = drive.getParameters();
        assertEquals(0xA5, params.port1status);
        assertEquals(0xC1, params.port2status);
        assertEquals(0, params.sector);
        assertEquals(0, params.sectorOffset);
        assertEquals(0, params.track);
    }

    @Test
    public void testDriveParametersAfterSelectThenDeselect() throws Exception {
        drive.mount(image);
        drive.select();
        drive.deselect();

        DriveParameters params = drive.getParameters();
        assertEquals(0xE7, params.port1status);
        assertEquals(0xC1, params.port2status);
        assertTrue(drive.isMounted());
    }

    @Test
    public void testSelectWithoutMount() {
        assertFalse(drive.select());
        assertFalse(drive.isSelected());
    }

    @Test
    public void testPort2statusIsFFWhenHeadIsNotLoaded() throws Exception {
        drive.mount(image);
        drive.select();
        assertEquals(0xFF, drive.getPort2status() & 0xFF);

        drive.writeToPort2(0x04);
        assertEquals(0, drive.getPort1status() & 0x04);
        assertEquals(0xC1, drive.getPort2status() & 0xFF);
    }

    @Test
    public void testReadAllData() throws Exception {
        drive.mount(image);
        drive.select();

        assertEquals(0, drive.getPort1status() & 0x40); // track 0

        int expectedData = 0;
        for (int track = 0; track < TRACKS_COUNT; track++) {
            assertEquals(track, drive.getTrack());

            drive.writeToPort2(0x04); // head load
            for (int sector = 0; sector < SECTORS_PER_TRACK; sector++) {
                assertEquals(sector, drive.getSector());

                for (int offset = 0; offset < SECTOR_SIZE; offset++) {
                    assertEquals(offset, drive.getOffset());
                    assertEquals(expectedData++, drive.readData());
                }
                drive.nextSectorIfHeadIsLoaded();
            }
            drive.writeToPort2(0x08); // head unload
            assertEquals(0, drive.getPort1status() & 0x02); // head can be moved
            drive.writeToPort2(0x01); // step in
        }
    }

    @Test
    public void testWriteAllData() throws Exception {
        drive.mount(image);
        drive.select();

        int writtenData = 1;
        for (int track = 0; track < TRACKS_COUNT; track++) {
            assertEquals(track, drive.getTrack());

            drive.writeToPort2(0x04); // head load
            assertEquals(0, drive.getPort1status() & 0x04); // head loaded

            for (int sector = 0; sector < SECTORS_PER_TRACK; sector++) {
                assertEquals(sector, drive.getSector());

                drive.writeToPort2(0x80); // write enable
                assertTrue(drive.isWriting());
                for (int offset = 0; offset < SECTOR_SIZE; offset++) {
                    assertEquals(offset, drive.getOffset());
                    assertEquals(0, drive.getPort1status() & 0x01); // enter new write data
                    drive.writeData(writtenData++);
                }
                assertFalse(drive.isWriting());
                drive.nextSectorIfHeadIsLoaded();
            }
            drive.writeToPort2(0x08); // head unload
            drive.writeToPort2(0x01); // step in
        }
        byte[] content = Files.readAllBytes(image);
        for (int i = 0; i < IMAGE_SIZE; i++) {
            assertEquals(i + 1, content[i]);
        }
    }

    @Test
    public void testWriteAfterSectorEndStopsWriting() throws Exception {
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x04);
        drive.writeToPort2(0x80);
        drive.writeData(0x55);
        drive.writeData(0x56);

        drive.writeData(0x57);

        assertEquals(1, drive.getPort1status() & 0x01); // write circuit not ready
        assertEquals(List.of((byte) 0x55, (byte) 0x56, (byte) 2), List.of(
                Files.readAllBytes(image)[0], Files.readAllBytes(image)[1], Files.readAllBytes(image)[2]));
    }

    @Test
    public void testStepInLeavesTrack0AndStepOutReturns() throws Exception {
        drive.mount(image);
        drive.select();
        assertEquals(0, drive.getPort1status() & 0x40);

        drive.writeToPort2(0x01);
        assertEquals(1, drive.getTrack());
        assertEquals(0x40, drive.getPort1status() & 0x40);

        drive.writeToPort2(0x02);
        assertEquals(0, drive.getTrack());
        assertEquals(0, drive.getPort1status() & 0x40);

        drive.writeToPort2(0x02);
        assertEquals(0, drive.getTrack());
    }

    @Test
    public void testNextSectorReportsInterruptOnlyIfEnabled() throws Exception {
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x04);
        assertFalse(drive.nextSectorIfHeadIsLoaded());
        drive.nextSectorIfHeadIsLoaded();

        drive.writeToPort2(0x10);
        assertTrue(drive.isInterruptsEnabled());
        assertTrue(drive.nextSectorIfHeadIsLoaded());
        assertFalse(drive.nextSectorIfHeadIsLoaded()); // the same sector, now "true"

        drive.writeToPort2(0x20);
        assertFalse(drive.nextSectorIfHeadIsLoaded());
    }

    @Test
    public void testStatusShowsEnabledInterrupts() throws Exception {
        drive.mount(image);
        drive.select();
        assertEquals(0xA5, drive.getPort1status() & 0xFF);

        drive.writeToPort2(0x10);
        assertEquals(0x85, drive.getPort1status() & 0xFF);
        drive.deselect();
        assertEquals(0xE7, drive.getPort1status() & 0xFF);
        drive.select();
        assertEquals(0x85, drive.getPort1status() & 0xFF);

        drive.writeToPort2(0x20);
        assertEquals(0xA5, drive.getPort1status() & 0xFF);
    }

    @Test
    public void testNextSectorDoesNothingWhenHeadIsNotLoaded() throws Exception {
        drive.mount(image);
        drive.select();
        drive.nextSectorIfHeadIsLoaded();
        assertEquals(0, drive.getSector());
    }

    @Test
    public void testReadBeyondImageGivesZero() throws Exception {
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x01);
        drive.writeToPort2(0x01);
        drive.writeToPort2(0x04);
        assertEquals(0, drive.readData());
    }

    @Test
    public void testReadWithoutImageGivesZero() {
        assertEquals(0, drive.readData());
        drive.writeData(5); // ignored
    }

    @Test
    public void testReadOnlyImageIsNotWritten() throws Exception {
        Files.setPosixFilePermissions(image, PosixFilePermissions.fromString("r--r--r--"));
        drive.mount(image);
        assertTrue(drive.isReadOnly());
        drive.select();
        drive.writeToPort2(0x04);
        drive.writeToPort2(0x80);
        drive.writeData(0x55);

        assertEquals(0, Files.readAllBytes(image)[0]);
        assertEquals(1, drive.getOffset());
    }

    @Test
    public void testResetKeepsImage() throws Exception {
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x01);
        drive.writeToPort2(0x10);

        drive.reset();

        assertTrue(drive.isMounted());
        assertFalse(drive.isSelected());
        assertFalse(drive.isInterruptsEnabled());
        assertEquals(0, drive.getTrack());
        assertEquals(0xE7, drive.getPort1status() & 0xFF);
    }

    @Test
    public void testSetGeometryResetsPositionAndKeepsImage() throws Exception {
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x01);

        drive.setGeometry(4, 1);

        assertTrue(drive.isMounted());
        assertEquals(0, drive.getTrack());
        assertEquals(4, drive.getSectorSize());
        assertEquals(1, drive.getSectorsPerTrack());
        drive.select();
        drive.writeToPort2(0x01);
        drive.writeToPort2(0x04);
        assertEquals(4, drive.readData());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTooManySectorsPerTrackAreRejected() {
        drive.setGeometry(137, 33);
    }

    @Test
    public void testAccessCpmIsRefusedWhileTheGuestWrites() throws Exception {
        drive = new Drive(0, ControllerType.DCDD, 137, 32);
        drive.mount(image);
        drive.select();
        drive.writeToPort2(0x04);
        drive.writeToPort2(0x80);
        CpmFormat format = CpmFormat.load(Path.of("src/main/files/config/88-floppy/cpm-formats.yaml")).get(0);

        try {
            drive.accessCpm(format, true, io -> null);
            fail("Writing must be refused");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("writing"));
        }
    }

    @Test
    public void testAccessCpmChecksGeometry() throws Exception {
        drive.mount(image);
        CpmFormat format = CpmFormat.load(Path.of("src/main/files/config/88-floppy/cpm-formats.yaml")).get(0);

        try {
            drive.accessCpm(format, false, io -> null);
            fail("The format does not match the drive");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("does not match"));
        }
    }
}
