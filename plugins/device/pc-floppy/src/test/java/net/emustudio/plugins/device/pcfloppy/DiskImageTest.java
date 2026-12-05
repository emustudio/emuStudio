/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class DiskImageTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void completedWritePersistsAtTheSelectedSectorAfterReopening() throws Exception {
        Path raw = temp.newFile("disk.img").toPath();
        Files.write(raw, new byte[1536]);
        byte[] sector = new byte[512];
        Arrays.fill(sector, (byte) 0x5c);

        try (DiskImage writable = DiskImage.open(raw, 1536, false)) {
            writable.write(1, sector, sector.length);
        }
        byte[] before = new byte[512], written = new byte[512], after = new byte[512];
        try (DiskImage reopened = DiskImage.open(raw, 1536, true)) {
            reopened.read(0, before);
            reopened.read(1, written);
            reopened.read(2, after);
        }

        assertArrayEquals("The selected sector is durable", sector, written);
        assertArrayEquals("Preceding sector is preserved", new byte[512], before);
        assertArrayEquals("Following sector is preserved", new byte[512], after);
    }

    @Test
    public void invalidCapacityReleasesTheImageForTheCorrectGeometry() throws Exception {
        Path raw = temp.newFile("disk.img").toPath();
        Files.write(raw, new byte[1024]);

        IOException error = assertThrows(IOException.class, () -> DiskImage.open(raw, 1536, false));

        assertTrue(error.getMessage(), error.getMessage().contains("exactly 1536 bytes"));

        byte[] first = new byte[512];
        try (DiskImage corrected = DiskImage.open(raw, 1024, true)) {
            corrected.read(0, first);
        }

        assertArrayEquals(new byte[512], first);
    }
}
