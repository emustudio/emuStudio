/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcdisk.DiskDrive.SECTOR_BYTES;
import static net.emustudio.plugins.device.pcdisk.TestSettings.emptySettings;
import static org.junit.Assert.*;

public class DiskDriveTest {
    private final DiskDrive drive = new DiskDrive(emptySettings(), 0);
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void tearDown() {
        drive.close();
    }

    @Test
    public void completedWritePersistsAtTheSelectedSectorAfterReopening() throws Exception {
        Path raw = image(DiskGeometry.XEBEC_5.sectors);
        byte[] sector = new byte[SECTOR_BYTES];
        Arrays.fill(sector, (byte) 0x5c);

        drive.selectMedia(raw, false);
        drive.write(drive.generation(), 1, sector);
        drive.close();

        byte[] before = new byte[SECTOR_BYTES], written = new byte[SECTOR_BYTES], after = new byte[SECTOR_BYTES];
        drive.selectMedia(raw, true);
        drive.read(drive.generation(), 0, before);
        drive.read(drive.generation(), 1, written);
        drive.read(drive.generation(), 2, after);

        assertArrayEquals("The selected sector is durable", sector, written);
        assertArrayEquals("Preceding sector is preserved", new byte[SECTOR_BYTES], before);
        assertArrayEquals("Following sector is preserved", new byte[SECTOR_BYTES], after);
    }

    @Test
    public void imageSizeDeterminesTheGeometry() throws Exception {
        for (DiskGeometry geometry : DiskGeometry.values()) {
            drive.selectMedia(image(geometry.sectors), false);
            assertEquals(geometry, drive.geometry());
        }
    }

    @Test
    public void imageOfUnsupportedSizeIsRejectedAndReleased() throws Exception {
        Path raw = image(DiskGeometry.XEBEC_5.sectors - 1);

        IOException error = assertThrows(IOException.class, () -> drive.selectMedia(raw, false));

        assertTrue(error.getMessage(), error.getMessage().contains("exactly 5, 10, 15 or 25 MB"));
        assertFalse(drive.isMounted());
        setSectors(raw, DiskGeometry.XEBEC_5.sectors);
        drive.selectMedia(raw, false);
        assertTrue(drive.isMounted());
    }

    private Path image(int sectors) throws IOException {
        Path path = temp.newFile().toPath();
        setSectors(path, sectors);
        return path;
    }

    private static void setSectors(Path path, int sectors) throws IOException {
        try (var file = new RandomAccessFile(path.toFile(), "rw")) {
            file.setLength((long) sectors * SECTOR_BYTES);
        }
    }
}
