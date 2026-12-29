/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.TestSettings;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static net.emustudio.plugins.device.mits88floppy.ControllerType.MINIDISK_IMAGE_SIZE;
import static net.emustudio.plugins.device.mits88floppy.ControllerType.MINIDISK_SECTORS_PER_TRACK;
import static net.emustudio.plugins.device.mits88floppy.ControllerType.MINIDISK_SECTOR_SIZE;
import static net.emustudio.plugins.device.mits88floppy.ControllerType.MINIDISK_TRACKS;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class MinidiskTest {
    private static final int STEP_IN = 0x01;
    private static final int HEAD_UNLOAD = 0x08;
    private static final int WRITE = 0x80;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private DiskController controller;
    private Path image;

    @Before
    public void setUp() throws Exception {
        byte[] content = new byte[MINIDISK_IMAGE_SIZE];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i / MINIDISK_SECTOR_SIZE + i % MINIDISK_SECTOR_SIZE);
        }
        image = Files.write(folder.newFile("a.dsk").toPath(), content);
        controller = new DiskController(createNiceMock(Context8080.class),
                new FloppySettings(new TestSettings().with(FloppySettings.CONTROLLER_TYPE, "MDS")));
        controller.mount(0, image);
        controller.writeStatus(0);
    }

    @After
    public void tearDown() {
        controller.destroy();
    }

    @Test
    public void testHeadIsLoadedWhileDriveIsSelected() {
        assertEquals(0x21, controller.readStatus());
        controller.writeControl(HEAD_UNLOAD);
        assertEquals(0x21, controller.readStatus());
    }

    @Test
    public void testNoDriveResponds() {
        controller.writeStatus(1); // no image
        assertEquals((byte) 0xFF, controller.readStatus());
        assertEquals((byte) 0xFF, controller.readControl());
        controller.writeStatus(0x80);
        assertEquals((byte) 0xFF, controller.readStatus());
        assertEquals((byte) 0xFF, controller.readControl());
    }

    @Test
    public void testHeadStopsAtTheLastTrack() {
        for (int i = 0; i < 50; i++) {
            controller.writeControl(STEP_IN);
        }
        assertEquals(MINIDISK_TRACKS - 1, controller.getDrive(0).getTrack());
        assertEquals(0x61, controller.readStatus());

        findSector(MINIDISK_SECTORS_PER_TRACK - 1);
        assertEquals((byte) (MINIDISK_TRACKS * MINIDISK_SECTORS_PER_TRACK - 1), controller.readData());
    }

    @Test
    public void testSectorIsWrittenToItsPlace() throws Exception {
        controller.writeControl(STEP_IN);
        findSector(3);
        controller.writeControl(WRITE);
        byte[] expected = Files.readAllBytes(image);
        int position = (MINIDISK_SECTORS_PER_TRACK + 3) * MINIDISK_SECTOR_SIZE;
        for (int i = 0; i < MINIDISK_SECTOR_SIZE; i++) {
            assertEquals("ready for byte " + i, 0, controller.readStatus() & 0x01);
            controller.writeData(0xAA);
            expected[position + i] = (byte) 0xAA;
        }
        assertEquals("write is complete", 1, controller.readStatus() & 0x01);
        assertArrayEquals(expected, Files.readAllBytes(image));
    }

    @Test
    public void testTooSmallImageKeepsThePreviousOne() throws Exception {
        Path small = Files.write(folder.newFile("small.dsk").toPath(), new byte[MINIDISK_IMAGE_SIZE - 1]);
        assertThrows(IOException.class, () -> controller.mount(0, small));
        assertEquals(Optional.of(image), controller.getDrive(0).getImage());
    }

    private void findSector(int sector) {
        for (int i = 0; i < 2 * MINIDISK_SECTORS_PER_TRACK + 1; i++) {
            if ((controller.readControl() & 0x3F) == sector << 1) {
                return;
            }
        }
        throw new AssertionError("Sector " + sector + " was not found");
    }
}
