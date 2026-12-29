/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.cmdline;

import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static java.nio.file.StandardOpenOption.WRITE;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RunnerTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private static Result run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int exit = Runner.createCommandLine().setOut(new PrintWriter(out)).setErr(new PrintWriter(err)).execute(args);
        return new Result(exit, out.toString(), err.toString());
    }

    @Test
    public void testCreatesListsCopiesAndRemovesTrDosFiles() throws Exception {
        Path path = root().resolve("test.trd");
        Path raw = Files.write(root().resolve("in.bin"), new byte[]{1, 4, (byte) 250});
        Path hobeta = root().resolve("save.$C");

        Result created = run("-i", path.toString(), "create", "--label", "SPECTRUM");
        assertEquals(created.error, 0, created.exit);
        assertEquals(80 * 2 * 16 * 256, Files.size(path));
        assertTrue(run("-i", path.toString(), "info").output.contains("Free sectors: 2544"));
        Result imported = run("-i", path.toString(), "copy-in", raw.toString(), "--name", "PRIMER",
                "--load-address", "0x8000");
        assertEquals(imported.error, 0, imported.exit);
        String files = run("-i", path.toString(), "ls").output;
        assertTrue(files, files.matches("(?s).*PRIMER\\s+C\\s+32768\\s+3\\s+1\\s*"));

        Result copied = run("-i", path.toString(), "copy-out", "PRIMER", hobeta.toString(), "--type", "C");
        assertEquals(copied.error, 0, copied.exit);
        byte[] exported = Files.readAllBytes(hobeta);
        assertEquals(17 + 256, exported.length);
        assertArrayEquals(new byte[]{1, 4, (byte) 250}, Arrays.copyOfRange(exported, 17, 20));

        Path destination = root().resolve("another.trd");
        Path roundTrip = root().resolve("again.$C");
        assertEquals(0, run("-i", destination.toString(), "create").exit);
        Path unpadded = Files.write(root().resolve("unpadded.$C"), Arrays.copyOf(exported, 17 + 3));
        assertEquals(0, run("-i", destination.toString(), "copy-in", unpadded.toString()).exit);
        assertEquals(0, run("-i", destination.toString(), "copy-out", "PRIMER", roundTrip.toString()).exit);
        assertArrayEquals(exported, Files.readAllBytes(roundTrip));

        assertEquals(0, run("-i", path.toString(), "rm", "PRIMER").exit);
        assertFalse(run("-i", path.toString(), "list").output.contains("PRIMER"));
        byte[] disk = Files.readAllBytes(path);
        assertEquals(1, disk[0]);
        assertEquals(1, disk[8 * 256 + 0xE4]); // Entries including deleted files
        assertEquals(1, disk[8 * 256 + 0xF4]);
    }

    @Test
    public void testPreventsOverwriteAndChangesWhileImageIsMounted() throws Exception {
        Path path = root().resolve("test.trd");
        assertEquals(0, run("-i", path.toString(), "create", "--sides", "1", "--cylinders", "40").exit);
        assertEquals(40 * 16 * 256, Files.size(path));
        byte[] original = Files.readAllBytes(path);
        assertNotEquals(0, run("-i", path.toString(), "create").exit);
        try (TrdImage mounted = TrdImage.mount(path)) {
            Result busy = run("-i", path.toString(), "rm", "FILE");
            assertNotEquals(0, busy.exit);
            assertTrue(busy.error, busy.error.contains("TRD image is in use"));
        }
        assertArrayEquals(original, Files.readAllBytes(path));
    }

    @Test
    public void testRejectsRawImportsWithoutBothGuestMetadataFields() throws Exception {
        Path path = root().resolve("test.trd");
        Path raw = Files.write(root().resolve("in.bin"), new byte[]{11, 22});
        assertEquals(0, run("-i", path.toString(), "create").exit);
        byte[] original = Files.readAllBytes(path);
        assertNotEquals(0, run("-i", path.toString(), "copy-in", raw.toString(), "--name", "MISSING").exit);
        assertNotEquals(0, run("-i", path.toString(), "copy-in", raw.toString(), "--name", "OVERFLOW",
                "--load-address", "65535").exit);
        assertArrayEquals(original, Files.readAllBytes(path));
    }

    @Test
    public void testRejectsExportWhenAnAllocatedSectorIsMissing() throws Exception {
        Path image = root().resolve("truncated.trd");
        byte[] code = new byte[257];
        code[256] = 42;
        Path raw = Files.write(root().resolve("code.bin"), code);
        assertEquals(0, run("-i", image.toString(), "create").exit);
        assertEquals(0, run("-i", image.toString(), "copy-in", raw.toString(),
                "--name", "PRIMER", "--load-address", "32768").exit);
        try (FileChannel disk = FileChannel.open(image, WRITE)) {
            long firstDataSector = TrdImage.SECTORS_PER_TRACK;
            disk.truncate((firstDataSector + 1) * TrdImage.SECTOR_SIZE);
        }

        Path destination = root().resolve("primer.$C");
        Result copied = run("-i", image.toString(), "copy-out", "PRIMER", destination.toString());
        assertNotEquals(0, copied.exit);
        assertTrue(copied.error, copied.error.contains("TRD file data is truncated"));
        assertFalse(Files.exists(destination));
    }

    private Path root() {
        return temp.getRoot().toPath();
    }

    private static final class Result {
        private final int exit;
        private final String output;
        private final String error;

        private Result(int exit, String output, String error) {
            this.exit = exit;
            this.output = output;
            this.error = error;
        }
    }
}
