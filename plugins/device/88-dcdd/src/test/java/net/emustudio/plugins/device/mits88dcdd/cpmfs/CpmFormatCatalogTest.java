/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.io.cpmfs.Position;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.junit.Assert.*;

public class CpmFormatCatalogTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testInstalledFormatsMatchPhysicalDriveGeometry() {
        assertEquals(List.of("cpm1-simh", "cpm2-simh", "cpm3-simh", "cpm2-zsdos-simh", "cpm3-altair8-deramp"),
                CpmFormatCatalog.loadForDrive(137, 32).stream().map(format -> format.id).collect(Collectors.toList()));
        assertEquals(List.of("cpm2-altair-minidisk-deramp"),
                CpmFormatCatalog.loadForDrive(137, 16).stream().map(format -> format.id).collect(Collectors.toList()));
        assertTrue(CpmFormatCatalog.loadForDrive(137, 26).isEmpty());
        assertTrue(CpmFormatCatalog.loadForDrive(128, 32).isEmpty());
    }

    @Test
    public void testInstalledFormatsIncludeEverySectorOfTheFinalBlock() throws Exception {
        for (CpmFormat format : CpmFormat.load(CpmFormatCatalog.defaultPath())) {
            Path disk = folder.getRoot().toPath().resolve(format.id + ".dsk");
            DriveIO.format(disk, format);

            try (DriveIO io = new DriveIO(disk, format, READ)) {
                Position sector = format.blockToPosition(format.dpb.dsm);
                for (int record = 0; record < format.recordsPerBlock; record++) {
                    assertTrue(format.id, format.positionToOffset(sector) + format.sectorSize <= Files.size(disk));
                    sector.next(format.dpb.spt);
                }
                assertEquals(format.id, format.recordsPerBlock, io.readBlock(format.dpb.dsm).size());
                assertEquals(format.id, 0, new CpmFileSystem(io).listExistingFiles().count());
            }
        }
    }

    @Test
    public void testFormatWritesSectorHeadersForChecksumCheckingBios() throws Exception {
        CpmFormat format = CpmFormatCatalog.loadForDrive(137, 16).get(0);
        Path disk = folder.getRoot().toPath().resolve("minidisk.dsk");
        DriveIO.format(disk, format);

        int directorySector = Math.toIntExact(format.positionToOffset(format.blockToPosition(0)));
        byte[] image = Files.readAllBytes(disk);
        assertEquals((byte) 0x84, image[directorySector]); // Track 4 with sync bit.
        assertEquals((byte) 0x80, image[directorySector + 4]); // Sum of 128 E5h bytes.
        assertEquals((byte) 0xE5, image[directorySector + 7]); // First directory entry is unused.
        assertEquals((byte) 0xFF, image[directorySector + 135]); // Stop byte.
    }

    @Test
    public void testDeRampCpm3ProfileWritesBiosLayoutAndExtents() throws Exception {
        CpmFormat format = CpmFormat.load(CpmFormatCatalog.defaultPath()).stream()
                .filter(candidate -> candidate.id.equals("cpm3-altair8-deramp"))
                .findFirst().orElseThrow();

        Path image = folder.getRoot().toPath().resolve("deramp.dsk");
        DriveIO.format(image, format);
        byte[] binary = new byte[38_400];
        new Random(550).nextBytes(binary);
        byte[] text = {65, 13, 10, 26};
        try (DriveIO drive = new DriveIO(image, format, READ, WRITE)) {
            CpmFileSystem fs = new CpmFileSystem(drive);
            fs.writeFileBytes("QAIN.BIN", binary);
            fs.writeFileBytes("QAIN.TXT", text);
            assertArrayEquals(binary, fs.readFileBytes("QAIN.BIN"));
            assertArrayEquals(text, fs.readFileBytes("QAIN.TXT"));
        }

        byte[] disk = Files.readAllBytes(image);
        int directory = (2 * 32) * 137 + 3;
        int[] recordCounts = {128, 128, 44};
        for (int extent = 0; extent < recordCounts.length; extent++) {
            int entry = directory + extent * 32;
            assertEquals(extent, disk[entry + 12]);
            assertEquals(recordCounts[extent], disk[entry + 15] & 0xFF);
            assertEquals(2 + extent * 8, disk[entry + 16]);
            assertEquals(0, disk[entry + 24]);
        }

        // Logical sector 17 translates to 9, then lands in slot 25 on data tracks.
        int systemRecord = (3 * 32 + 9) * 137 + 3;
        int dataRecord = (6 * 32 + 25) * 137 + 7;
        assertArrayEquals(Arrays.copyOfRange(binary, 17 * 128, 18 * 128),
                Arrays.copyOfRange(disk, systemRecord, systemRecord + 128));
        assertArrayEquals(Arrays.copyOfRange(binary, 113 * 128, 114 * 128),
                Arrays.copyOfRange(disk, dataRecord, dataRecord + 128));
        assertEquals(9, disk[dataRecord - 6]);
    }
}
