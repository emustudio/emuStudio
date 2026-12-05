/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.function.IntConsumer;

import static net.emustudio.plugins.device.pcdisk.DiskDrive.SECTOR_BYTES;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class FixedDiskControllerTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private final DiskDrive drive0 = new DiskDrive(PluginSettings.UNAVAILABLE, "");
    private final DiskDrive drive1 = new DiskDrive(PluginSettings.UNAVAILABLE, "1");
    private final FixedDiskController controller = new FixedDiskController(drive0, drive1);
    private final Capture<byte[]> buffer = newCapture();
    private final Capture<IntConsumer> completion = newCapture();
    private boolean dmaEnabled = true;

    @Before
    public void setUp() throws Exception {
        drive0.initialize();
        drive1.initialize();
        DmaContext dma = niceMock(DmaContext.class);
        expect(dma.isEnabled(3)).andAnswer(() -> dmaEnabled).anyTimes();
        expect(dma.transfer(eq(3), isNull(), capture(buffer), anyBoolean(), capture(completion)))
                .andReturn(true).anyTimes();
        replay(dma);
        controller.attach(dma, null, null, 5, 3);
        controller.writeData(0x323, 1);
    }

    @After
    public void tearDown() {
        drive0.close();
        drive1.close();
    }

    @Test
    public void bothDrivesUseTheirOwnGeometryPositionAndImage() throws Exception {
        DiskGeometry small = DiskGeometry.XEBEC_5;
        DiskGeometry large = DiskGeometry.XEBEC_10;
        mount(drive0, small, 20, 0x11);
        mount(drive1, large, 121, 0x22);
        assertEquals(0xf3, controller.readData(0x322).intValue());

        command(8, 0, 0, 1, 3);
        assertEquals(0x11, buffer.getValue()[0]);
        completeDma();
        assertEquals(0, controller.readData(0x320).intValue());

        command(8, 1, 1, 3, 2);
        assertEquals(0x22, buffer.getValue()[0]);
        completeDma();
        assertEquals(0x20, controller.readData(0x320).intValue());
        assertEquals(1, controller.snapshot(0).head);
        assertEquals(3, controller.snapshot(1).head);
        assertEquals(0, controller.snapshot(0).cylinder);
        assertEquals(1, controller.snapshot(1).cylinder);
        assertEquals(21, drive0.nextSector());
        assertEquals(122, drive1.nextSector());

        command(0x0a, 1, 1, 3, 2);
        Arrays.fill(buffer.getValue(), (byte) 0x44);
        completeDma();
        assertEquals(0x20, controller.readData(0x320).intValue());
        assertEquals(0x44, firstByte(drive1, 121));
        assertEquals(0x11, firstByte(drive0, 20));
    }

    @Test
    public void delayedTransferTracksOnlyTheAddressedDriveMedia() throws Exception {
        DiskGeometry geometry = DiskGeometry.XEBEC_10;
        mount(drive1, geometry, 0, 0x22);
        dmaEnabled = false;
        command(0x0a, 1, 0, 0, 0);
        assertTrue(controller.snapshot(0).pendingDma);
        assertEquals(1, controller.snapshot(0).selectedDrive);
        mount(drive0, geometry, 0, 0x11);

        dmaEnabled = true;
        controller.advance();
        Arrays.fill(buffer.getValue(), (byte) 0x44);
        completeDma();
        assertEquals(0x20, controller.readData(0x320).intValue());
        assertEquals(0x44, firstByte(drive1, 0));

        command(0x0a, 1, 0, 0, 0);
        Arrays.fill(buffer.getValue(), (byte) 0x33);
        mount(drive1, geometry, 0, 0x55);
        completeDma();
        assertEquals(0x22, controller.readData(0x320).intValue());
        assertEquals(0x55, firstByte(drive1, 0));
        assertEquals(0x11, firstByte(drive0, 0));
    }

    private void command(int operation, int unit, int cylinder, int head, int sector) {
        controller.writeData(0x322, 0);
        for (int value : new int[]{operation, unit << 5 | head, sector, cylinder, 1, 0}) {
            controller.writeData(0x320, value);
        }
    }

    private void completeDma() {
        completion.getValue().accept(SECTOR_BYTES);
        completion.reset();
        buffer.reset();
    }

    private void mount(DiskDrive drive, DiskGeometry geometry, int sector, int marker) throws Exception {
        var image = temp.newFile();
        try (var file = new RandomAccessFile(image, "rw")) {
            file.setLength((long) geometry.sectors() * SECTOR_BYTES);
            file.seek((long) sector * SECTOR_BYTES);
            file.write(marker);
        }
        drive.selectMedia(image.toPath(), geometry, false);
    }

    private static int firstByte(DiskDrive drive, int sector) throws Exception {
        byte[] data = new byte[SECTOR_BYTES];
        drive.read(drive.generation(), sector, data);
        return data[0] & 0xff;
    }
}
