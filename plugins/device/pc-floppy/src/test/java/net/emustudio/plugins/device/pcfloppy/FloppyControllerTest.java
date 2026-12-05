/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;
import static org.junit.Assert.*;

public class FloppyControllerTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void allFourDrivesHaveIndependentPositionsAndMedia() throws Exception {
        DiskGeometry geometry = DiskGeometry.FLOPPY_180;
        DiskDrive[] drives = new DiskDrive[FloppyContext.DRIVE_COUNT];
        Arrays.setAll(drives, i -> new DiskDrive(PluginSettings.UNAVAILABLE, ""));
        FloppyController controller = new FloppyController(drives);
        try {
            for (int unit = 0; unit < drives.length; unit++) {
                drives[unit].initialize();
                byte[] image = new byte[geometry.sectors() * SECTOR_BYTES];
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
                assertArrayEquals(new int[]{unit, 0, 0, unit + 1, 0, 1, 2}, result(controller));
            }

            command(controller, 0x45, 3, 4, 0, 1, 2, 1, 0x2a, 0xff);
            for (int i = 0; i < SECTOR_BYTES; i++) controller.writeData(0x3f5, 0x99);
            assertArrayEquals(new int[]{3, 0, 0, 4, 0, 1, 2}, result(controller));
            byte[] written = new byte[SECTOR_BYTES];
            drives[3].read(drives[3].generation(), 4 * geometry.sectorsPerTrack(), written);
            assertEquals(0x99, written[0] & 0xff);
            drives[0].read(drives[0].generation(), 4 * geometry.sectorsPerTrack(), written);
            assertEquals(0x10, written[0] & 0xff);
        } finally {
            for (DiskDrive drive : drives) drive.close();
        }
    }

    private static void command(FloppyController controller, int... bytes) {
        for (int value : bytes) controller.writeData(0x3f5, value);
    }

    private static int[] result(FloppyController controller) {
        int[] bytes = new int[7];
        Arrays.setAll(bytes, i -> controller.readData(0x3f5));
        return bytes;
    }
}
