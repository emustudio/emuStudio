/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class CpmFilesTest {
    private static final Path CATALOG = Path.of("src/main/files/config/88-floppy/cpm-formats.yaml");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private Drive drive;

    @After
    public void tearDown() {
        if (drive != null) {
            drive.umount();
        }
    }

    @Test
    public void testFilesAreCopiedBothWaysAndDeletedInEveryFormat() throws Exception {
        byte[] content = new byte[20000]; // more than one extent
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i * 7);
        }
        Path source = Files.write(path("data.bin"), content);

        for (CpmFormat format : CpmFormatCatalog.load(CATALOG).getFormats()) {
            CpmFiles files = mountNewDisk(format);
            files.upload(List.of(source));

            CpmFiles.Entry entry = new CpmFiles.Entry(0, "DATA.BIN");
            assertEquals(format.id, List.of(entry), files.list());

            Path host = folder.newFolder().toPath();
            assertEquals(format.id, Map.of(), files.download(List.of(entry), host));
            byte[] copy = Files.readAllBytes(host.resolve("DATA.BIN"));
            assertArrayEquals(format.id, content, Arrays.copyOf(copy, content.length));
            assertEquals(format.id, Set.of(entry), files.download(List.of(entry), host).keySet());

            files.delete(List.of(entry));
            assertEquals(format.id, List.of(), files.list());
            drive.umount();
        }
    }

    @Test
    public void testWriteProtectedDriveIsOnlyRead() throws Exception {
        CpmFiles files = mountNewDisk(CpmFormatCatalog.load(CATALOG).find("cpm2-simh").orElseThrow());
        Path file = Files.writeString(path("a.txt"), "x");
        files.upload(List.of(file));
        List<CpmFiles.Entry> entries = files.list();

        drive.setWriteProtected(true);

        assertEquals(entries, files.list());
        assertThrows(IOException.class, () -> files.delete(entries));
        assertThrows(IOException.class, () -> files.upload(List.of(Files.writeString(path("b.txt"), "x"))));
        assertEquals(entries, files.list());
    }

    private CpmFiles mountNewDisk(CpmFormat format) throws IOException {
        Path image = path(format.id + ".dsk");
        DriveIO.format(image, format);
        drive = new Drive(0, ControllerType.DCDD, format.sectorSize, format.dpb.driveSpt);
        drive.mount(image);
        return new CpmFiles(drive, format);
    }

    private Path path(String name) {
        return folder.getRoot().toPath().resolve(name);
    }
}
