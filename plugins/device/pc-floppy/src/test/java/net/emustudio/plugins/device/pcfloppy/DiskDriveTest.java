/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcfloppy.DiskDrive.SECTOR_BYTES;
import static org.junit.Assert.*;

public class DiskDriveTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private final DiskDrive drive = new DiskDrive(PluginSettings.UNAVAILABLE, 0);

    @After
    public void close() {
        drive.close();
    }

    @Test
    public void completedWritePersistsAtTheSelectedSectorAfterRemounting() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        byte[] sector = new byte[SECTOR_BYTES];
        Arrays.fill(sector, (byte) 0x5c);

        drive.selectMedia(raw, DiskGeometry.FLOPPY_160, false);
        drive.write(drive.generation(), 1, sector, sector.length);
        drive.selectMedia(raw, DiskGeometry.FLOPPY_160, true);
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
    public void wrongImageSizeIsRejectedAndReleasedForTheMatchingGeometry() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        int expected = DiskGeometry.FLOPPY_180.sectors * SECTOR_BYTES;

        IOException error = assertThrows(IOException.class,
                () -> drive.selectMedia(raw, DiskGeometry.FLOPPY_180, false));

        assertTrue(error.getMessage(), error.getMessage().contains("exactly " + expected + " bytes"));
        assertFalse(drive.isMounted());
        drive.selectMedia(raw, DiskGeometry.FLOPPY_160, false);
        assertTrue(drive.isMounted());
    }

    @Test
    public void failedRemountOfTheSameImageKeepsThePreviousMedia() throws Exception {
        Path raw = image(DiskGeometry.FLOPPY_160);
        drive.selectMedia(raw, DiskGeometry.FLOPPY_160, false);

        assertThrows(IOException.class, () -> drive.selectMedia(raw, DiskGeometry.FLOPPY_180, true));

        assertEquals(raw.toAbsolutePath().normalize().toString(), drive.mountedImage());
        assertEquals(DiskGeometry.FLOPPY_160, drive.geometry());
        assertFalse(drive.isReadOnly());
        drive.write(drive.generation(), 0, new byte[SECTOR_BYTES], SECTOR_BYTES);
    }

    @Test
    public void staleGenerationIsRejectedAfterMediaChange() throws Exception {
        drive.selectMedia(image(DiskGeometry.FLOPPY_160), DiskGeometry.FLOPPY_160, false);
        long generation = drive.generation();

        drive.selectMedia(image(DiskGeometry.FLOPPY_160), DiskGeometry.FLOPPY_160, false);

        assertThrows(IOException.class, () -> drive.read(generation, 0, new byte[SECTOR_BYTES]));
    }

    private Path image(DiskGeometry geometry) throws IOException {
        return Files.write(temp.newFile().toPath(), new byte[geometry.sectors * SECTOR_BYTES]);
    }
}
