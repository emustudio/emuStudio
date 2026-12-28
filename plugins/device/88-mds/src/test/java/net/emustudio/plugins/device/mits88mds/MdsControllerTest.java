/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.plugin.device.DeviceContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class MdsControllerTest {
    private final MdsController controller = new MdsController();
    private Path image;
    private DeviceContext<Byte> status;
    private DeviceContext<Byte> control;
    private DeviceContext<Byte> data;

    @Before
    public void setUp() throws Exception {
        image = Files.createTempFile("88-mds", ".dsk");
        Files.write(image, new byte[(int) MdsDrive.IMAGE_SIZE]);
        controller.attach(0, image);
        status = controller.statusPort();
        control = controller.controlPort();
        data = controller.dataPort();
        status.write(MdsController.STATUS_PORT, (byte) 0);
        control.read(MdsController.CONTROL_PORT);
        control.read(MdsController.CONTROL_PORT);
    }

    @After
    public void tearDown() throws Exception {
        controller.close();
        Files.deleteIfExists(image);
    }

    @Test
    public void testReadsRawSectorBytes() throws Exception {
        byte[] imageBytes = Files.readAllBytes(image);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            imageBytes[i] = (byte) i;
        }
        Files.write(image, imageBytes);

        byte[] actual = new byte[MdsDrive.SECTOR_SIZE];
        for (int i = 0; i < actual.length; i++) {
            actual[i] = data.read(MdsController.DATA_PORT);
        }

        byte[] expected = new byte[MdsDrive.SECTOR_SIZE];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) i;
        }
        assertArrayEquals(expected, actual);
    }

    @Test
    public void testWritesCompleteRawSector() throws Exception {
        control.write(MdsController.CONTROL_PORT, (byte) 0x80);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            data.write(MdsController.DATA_PORT, (byte) (255 - i));
        }
        controller.detach(0);

        byte[] imageBytes = Files.readAllBytes(image);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            assertEquals((byte) (255 - i), imageBytes[i]);
        }
    }

    @Test
    public void testClampsTrackToMinidiskGeometry() {
        for (int i = 0; i < 50; i++) {
            control.write(MdsController.CONTROL_PORT, (byte) 1);
        }
        assertEquals(MdsDrive.TRACKS - 1, controller.getTrack(0));
    }

    @Test
    public void testReportsNoDriveWhenUnattachedDriveSelected() {
        status.write(MdsController.STATUS_PORT, (byte) 1);
        assertEquals(0xFF, status.read(MdsController.STATUS_PORT) & 0xFF);
        assertEquals(0xFF, control.read(MdsController.CONTROL_PORT) & 0xFF);
    }

    @Test
    public void testFailedMountKeepsThePreviousImage() throws Exception {
        Path tooShort = Files.createTempFile("88-mds", ".dsk");
        try {
            assertThrows(IOException.class, () -> controller.attach(0, tooShort));
            assertEquals(Optional.of(image), controller.getImage(0));
        } finally {
            Files.delete(tooShort);
        }
    }
}
