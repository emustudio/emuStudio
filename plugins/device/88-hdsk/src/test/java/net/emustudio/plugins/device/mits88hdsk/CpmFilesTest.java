/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class CpmFilesTest {

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void testFilesAreCopiedBothWaysAndDeleted() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            byte[] content = new byte[20000]; // more than one extent
            for (int i = 0; i < content.length; i++) {
                content[i] = (byte) (i * 7);
            }
            files.upload(Files.write(path("data.bin"), content));
            files.upload(Files.write(path("EMPTY.TXT"), new byte[0]));

            List<CpmFiles.Entry> entries = files.list();
            assertEquals(List.of(new CpmFiles.Entry(0, "DATA.BIN"), new CpmFiles.Entry(0, "EMPTY.TXT")), entries);

            files.download(entries.get(0), path("copy.bin"));
            files.download(entries.get(1), path("copy.txt"));
            byte[] copy = Files.readAllBytes(path("copy.bin"));
            assertArrayEquals(content, Arrays.copyOf(copy, content.length));
            assertEquals(0, Files.size(path("copy.txt")));

            files.delete(entries.get(0));
            assertEquals(List.of(entries.get(1)), files.list());
        }
    }

    @Test
    public void testDownloadKeepsAnExistingHostFile() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            files.upload(Files.writeString(path("A.TXT"), "disk"));
            Path target = Files.writeString(path("target"), "host");

            assertThrows(IOException.class, () -> files.download(files.list().get(0), target));

            assertEquals("host", Files.readString(target));
        }
    }

    @Test
    public void testUploadRefusesExistingAndInvalidNames() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            Path file = Files.writeString(path("A.TXT"), "x");
            files.upload(file);

            assertThrows(IOException.class, () -> files.upload(file));
            Path longName = Files.writeString(path("too-long-name.text"), "x");
            assertThrows(IOException.class, () -> files.upload(longName));
            assertEquals(1, files.list().size());
        }
    }

    @Test
    public void testSimhRefusesWritesDuringTransferAndAfterRemount() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            Path file = Files.writeString(path("A.TXT"), "x");

            controller.write(HdskController.PORT, (byte) HdskController.WRITE);
            assertThrows(IOException.class, () -> files.upload(file));
            controller.reset();

            Path image = controller.getImage(0).orElseThrow();
            controller.attach(0, image, true);
            assertThrows(IOException.class, () -> files.upload(file));
            assertTrue(files.list().isEmpty());

            Path other = path("other.dsk");
            controller.createImage(other);
            controller.attach(0, other, false);
            assertThrows(IOException.class, files::list);
        }
    }

    @Test
    public void testMitsReadsFilesFromAReadOnlyPlatter() throws Exception {
        try (MhdskController controller = new MhdskController(new PioBoard(0xA0, 2))) {
            CpmFiles files = mountNewDisk(controller);
            Path original = Files.writeString(path("TEXT.TXT"), "MITS test\r\n");
            files.upload(original);

            controller.attach(0, controller.getImage(0).orElseThrow(), true);
            List<CpmFiles.Entry> entries = files.list();
            files.download(entries.get(0), path("copy.txt"));

            assertArrayEquals(Files.readAllBytes(original), Files.readAllBytes(path("copy.txt")));
            assertThrows(IOException.class, () -> files.delete(entries.get(0)));
            assertEquals(entries, files.list());
        }
    }

    private CpmFiles mountNewDisk(DriveController controller) throws IOException {
        Path image = path("cpm.dsk");
        DriveIO.format(image, controller.getCpmFormat());
        controller.attach(0, image, false);
        return new CpmFiles(controller, 0, image);
    }

    private Path path(String name) {
        return temporary.getRoot().toPath().resolve(name);
    }
}
