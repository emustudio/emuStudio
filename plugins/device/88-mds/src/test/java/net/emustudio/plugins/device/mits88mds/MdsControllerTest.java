/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.plugin.device.DeviceContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class MdsControllerTest {
    private final MdsController controller = new MdsController();
    private Path image;
    private DeviceContext<Integer, Integer> status;
    private DeviceContext<Integer, Integer> control;
    private DeviceContext<Integer, Integer> data;

    @Before
    public void setUp() throws Exception {
        image = Files.createTempFile("88-mds", ".dsk");
        Files.write(image, new byte[(int) MdsDrive.IMAGE_SIZE]);
        controller.attach(0, image);
        status = controller.statusPort();
        control = controller.controlPort();
        data = controller.dataPort();
        status.writeData(MdsController.STATUS_PORT, 0);
        control.readData(MdsController.CONTROL_PORT);
        control.readData(MdsController.CONTROL_PORT);
    }

    @After
    public void tearDown() throws Exception {
        controller.close();
        Files.deleteIfExists(image);
    }

    @Test
    public void readsRawSectorBytes() throws Exception {
        byte[] imageBytes = Files.readAllBytes(image);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            imageBytes[i] = (byte) i;
        }
        Files.write(image, imageBytes);

        byte[] actual = new byte[MdsDrive.SECTOR_SIZE];
        for (int i = 0; i < actual.length; i++) {
            actual[i] = data.readData(MdsController.DATA_PORT).byteValue();
        }

        byte[] expected = new byte[MdsDrive.SECTOR_SIZE];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) i;
        }
        assertArrayEquals(expected, actual);
    }

    @Test
    public void writesCompleteRawSector() throws Exception {
        control.writeData(MdsController.CONTROL_PORT, 0x80);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            data.writeData(MdsController.DATA_PORT, ((255 - i)) & 0xFF);
        }
        controller.detach(0);

        byte[] imageBytes = Files.readAllBytes(image);
        for (int i = 0; i < MdsDrive.SECTOR_SIZE; i++) {
            assertEquals((byte) (255 - i), imageBytes[i]);
        }
    }

    @Test
    public void clampsTrackToMinidiskGeometry() {
        for (int i = 0; i < 50; i++) {
            control.writeData(MdsController.CONTROL_PORT, 1);
        }
        assertEquals(MdsDrive.TRACKS - 1, controller.track(0));
    }

    @Test
    public void reportsNoDriveWhenUnattachedDriveSelected() {
        status.writeData(MdsController.STATUS_PORT, 1);
        assertEquals(0xFF, status.readData(MdsController.STATUS_PORT).byteValue() & 0xFF);
        assertEquals(0xFF, control.readData(MdsController.CONTROL_PORT).byteValue() & 0xFF);
    }
}
