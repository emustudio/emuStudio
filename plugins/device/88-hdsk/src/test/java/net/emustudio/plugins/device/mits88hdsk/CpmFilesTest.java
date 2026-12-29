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
import java.util.Map;
import java.util.Set;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
            files.upload(List.of(
                    Files.write(path("data.bin"), content), Files.write(path("EMPTY.TXT"), new byte[0])));

            List<CpmFiles.Entry> entries = files.list();
            assertEquals(List.of(new CpmFiles.Entry(0, "DATA.BIN"), new CpmFiles.Entry(0, "EMPTY.TXT")), entries);

            Path host = temporary.newFolder().toPath();
            assertEquals(Map.of(), files.download(entries, host));
            byte[] copy = Files.readAllBytes(host.resolve("DATA.BIN"));
            assertArrayEquals(content, Arrays.copyOf(copy, content.length));
            assertEquals(0, Files.size(host.resolve("EMPTY.TXT")));

            files.delete(entries);
            assertEquals(List.of(), files.list());
        }
    }

    @Test
    public void testDownloadSavesOtherFilesIfSomeCannotBeSaved() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            for (String name : List.of("A.TXT", "B.TXT", "C.TXT", "D.TXT")) {
                files.upload(List.of(Files.writeString(path(name), "disk")));
            }
            replaceInImage("\0B       TXT", "\3B       TXT");
            replaceInImage("\0C       TXT", "\3../C    TXT");
            CpmFiles.Entry existing = new CpmFiles.Entry(0, "A.TXT");
            CpmFiles.Entry otherUser = new CpmFiles.Entry(3, "B.TXT");
            CpmFiles.Entry outside = new CpmFiles.Entry(3, "../C.TXT");
            CpmFiles.Entry last = new CpmFiles.Entry(0, "D.TXT");
            Path host = temporary.newFolder().toPath();
            Files.writeString(host.resolve("A.TXT"), "host");

            Map<CpmFiles.Entry, Exception> failures = files.download(files.list(), host);

            assertEquals(Set.of(existing, outside), failures.keySet());
            assertEquals("host", Files.readString(host.resolve("A.TXT")));
            assertTrue(Files.exists(host.resolve("user-3").resolve("B.TXT")));
            assertTrue(Files.exists(host.resolve("D.TXT")));
            assertFalse(Files.exists(host.resolve("C.TXT")));
            assertEquals(Set.of(existing, otherUser, outside, last), Set.copyOf(files.list()));
        }
    }

    @Test
    public void testDeletesAllFilesOrNone() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            files.upload(List.of(Files.writeString(path("A.TXT"), "x")));
            List<CpmFiles.Entry> entries = files.list();

            assertThrows(IOException.class,
                    () -> files.delete(List.of(entries.get(0), new CpmFiles.Entry(0, "MISSING.TXT"))));

            assertEquals(entries, files.list());
        }
    }

    @Test
    public void testUploadRefusesExistingAndInvalidNames() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            Path file = Files.writeString(path("A.TXT"), "x");
            files.upload(List.of(file));

            assertThrows(IOException.class, () -> files.upload(List.of(file)));
            Path longName = Files.writeString(path("too-long-name.text"), "x");
            assertThrows(IOException.class, () -> files.upload(List.of(longName)));

            Path other = Files.writeString(path("B.TXT"), "x");
            assertThrows("No file is copied", IOException.class, () -> files.upload(List.of(other, file)));
            Path sameName = Files.writeString(temporary.newFolder().toPath().resolve("b.txt"), "y");
            assertThrows(IOException.class, () -> files.upload(List.of(other, sameName)));
            assertEquals(List.of(new CpmFiles.Entry(0, "A.TXT")), files.list());
        }
    }

    @Test
    public void testSimhRefusesWritesDuringTransferAndAfterRemount() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            CpmFiles files = mountNewDisk(controller);
            Path file = Files.writeString(path("A.TXT"), "x");

            controller.write(HdskController.PORT, (byte) HdskController.WRITE);
            assertThrows(IOException.class, () -> files.upload(List.of(file)));
            controller.reset();

            Path image = controller.getImage(0).orElseThrow();
            controller.attach(0, image, true);
            assertThrows(IOException.class, () -> files.upload(List.of(file)));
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
            files.upload(List.of(original));

            controller.attach(0, controller.getImage(0).orElseThrow(), true);
            List<CpmFiles.Entry> entries = files.list();
            Path host = temporary.newFolder().toPath();
            files.download(entries, host);

            assertArrayEquals(Files.readAllBytes(original), Files.readAllBytes(host.resolve("TEXT.TXT")));
            assertThrows(IOException.class, () -> files.delete(entries));
            assertEquals(entries, files.list());
        }
    }

    private CpmFiles mountNewDisk(DriveController controller) throws IOException {
        Path image = path("cpm.dsk");
        DriveIO.format(image, controller.getCpmFormat());
        controller.attach(0, image, false);
        return new CpmFiles(controller, 0, image);
    }

    private void replaceInImage(String oldText, String newText) throws IOException {
        Path image = path("cpm.dsk");
        String content = Files.readString(image, ISO_8859_1);
        assertTrue(content.contains(oldText));
        Files.writeString(image, content.replace(oldText, newText), ISO_8859_1);
    }

    private Path path(String name) {
        return temporary.getRoot().toPath().resolve(name);
    }
}
