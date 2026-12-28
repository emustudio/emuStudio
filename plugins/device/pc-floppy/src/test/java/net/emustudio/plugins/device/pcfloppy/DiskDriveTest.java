/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;
import static net.emustudio.plugins.device.pcfloppy.TestSettings.emptySettings;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class DiskDriveTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private final DiskDrive drive = new DiskDrive(emptySettings(), 0);

    @After
    public void close() {
        drive.close();
    }

    @Test
    public void completedWritePersistsAtTheSelectedSectorAfterRemounting() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        byte[] sector = new byte[SECTOR_BYTES];
        Arrays.fill(sector, (byte) 0x5c);

        drive.selectMedia(raw, false);
        drive.write(drive.generation(), 1, sector, sector.length);
        drive.selectMedia(raw, true);
        byte[] before = new byte[SECTOR_BYTES], written = new byte[SECTOR_BYTES], after = new byte[SECTOR_BYTES];
        drive.read(drive.generation(), 0, before);
        drive.read(drive.generation(), 1, written);
        drive.read(drive.generation(), 2, after);

        assertTrue(drive.isReadOnly());
        assertArrayEquals("The selected sector is durable", sector, written);
        assertArrayEquals("Preceding sector is preserved", new byte[SECTOR_BYTES], before);
        assertArrayEquals("Following sector is preserved", new byte[SECTOR_BYTES], after);
    }

    @Test
    public void imageOfUnsupportedSizeIsRejectedAndReleased() throws Exception {
        Path raw = Files.write(temp.newFile().toPath(), new byte[SECTOR_BYTES]);

        IOException error = assertThrows(IOException.class, () -> drive.selectMedia(raw, false));

        assertTrue(error.getMessage(), error.getMessage().contains("exactly 160, 180, 320 or 360 KiB"));
        assertFalse(drive.isMounted());
        Files.write(raw, new byte[DiskGeometry.FLOPPY_180.sectors * SECTOR_BYTES]);
        drive.selectMedia(raw, false);
        assertEquals(DiskGeometry.FLOPPY_180, drive.geometry());
    }

    @Test
    public void failedRemountOfTheSameImageKeepsThePreviousMedia() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        drive.selectMedia(raw, true);
        assumeTrue(raw.toFile().setWritable(false) && !Files.isWritable(raw));

        assertThrows(IOException.class, () -> drive.selectMedia(raw, false));

        assertEquals(raw.toAbsolutePath().normalize(), drive.mountedImage());
        assertEquals(DiskGeometry.FLOPPY_160, drive.geometry());
        assertTrue(drive.isReadOnly());
        drive.read(drive.generation(), 0, new byte[SECTOR_BYTES]);
    }

    @Test
    public void imageCannotBeMountedTwice() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        drive.selectMedia(raw, true);

        try (DiskDrive other = new DiskDrive(emptySettings(), 1)) {
            assertThrows(IOException.class, () -> other.selectMedia(raw, true));
        }
    }

    @Test
    public void staleGenerationIsRejectedAfterMediaChange() throws Exception {
        drive.selectMedia(image(DiskGeometry.FLOPPY_160), false);
        long generation = drive.generation();

        drive.selectMedia(image(DiskGeometry.FLOPPY_160), false);

        assertThrows(IOException.class, () -> drive.read(generation, 0, new byte[SECTOR_BYTES]));
    }

    private Path image(DiskGeometry geometry) throws IOException {
        return Files.write(temp.newFile().toPath(), new byte[geometry.sectors * SECTOR_BYTES]);
    }
}
