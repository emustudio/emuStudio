/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88dcdd.cmdline;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class RunnerTest {
    private static final String CATALOG = "src/main/files/examples/altair8800/cpm-formats.yaml";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private Path image;
    private StringWriter out;
    private StringWriter err;

    @Before
    public void setUp() {
        image = folder.getRoot().toPath().resolve("disk.dsk");
    }

    private int run(String... args) {
        out = new StringWriter();
        err = new StringWriter();
        CommandLine cmdline = Runner.createCommandLine();
        cmdline.setOut(new PrintWriter(out));
        cmdline.setErr(new PrintWriter(err));
        return cmdline.execute(args);
    }

    private int cpmfs(String... args) {
        String[] all = new String[args.length + 7];
        all[0] = "-F";
        all[1] = CATALOG;
        all[2] = "-f";
        all[3] = "cpm2-simh";
        all[4] = "-i";
        all[5] = image.toString();
        all[6] = "cpmfs";
        System.arraycopy(args, 0, all, 7, args.length);
        return run(all);
    }

    private void assertCpmfs(String... args) {
        int exitCode = cpmfs(args);
        assertEquals(err.toString(), 0, exitCode);
    }

    @Test
    public void testListFormats() {
        assertEquals(0, run("-F", CATALOG, "-l"));
        assertTrue(out.toString().startsWith("cpm2-simh" + System.lineSeparator()));
        assertTrue(out.toString().contains("cpm3-simh"));
    }

    @Test
    public void testFormatCopyListAndCat() throws Exception {
        Path hostFile = folder.newFile("hello.txt").toPath();
        Files.writeString(hostFile, "Hello, CP/M");
        byte[] binary = new byte[300];
        for (int i = 0; i < binary.length; i++) {
            binary[i] = (byte) i;
        }
        Path binaryFile = folder.newFile("prog.com").toPath();
        Files.write(binaryFile, binary);

        assertCpmfs("format");
        assertTrue(Files.size(image) > 0);
        assertCpmfs("cp", hostFile.toString(), "cpm://HELLO.TXT");
        assertCpmfs("cp", binaryFile.toString(), ".");

        assertCpmfs("ls");
        assertTrue(out.toString().contains("HELLO.TXT"));
        assertTrue(out.toString().contains("PROG.COM"));

        assertCpmfs("cat", "HELLO.TXT");
        assertTrue(out.toString().startsWith("Hello, CP/M"));

        Path copied = folder.getRoot().toPath().resolve("copied.com");
        assertCpmfs("cp", "cpm://PROG.COM", copied.toString());
        byte[] read = Files.readAllBytes(copied);
        for (int i = 0; i < binary.length; i++) {
            assertEquals(binary[i], read[i]);
        }

        assertCpmfs("rm", "HELLO.TXT");
        assertCpmfs("ls");
        assertFalse(out.toString().contains("HELLO.TXT"));
        assertCpmfs("info");
        assertTrue(out.toString().contains("Number of files: 1"));
    }

    @Test
    public void testRemovingMissingFileFails() throws Exception {
        assertCpmfs("format");
        assertNotEquals(0, cpmfs("rm", "MISSING.COM"));
        assertTrue(err.toString().contains("File not found"));
    }

    @Test
    public void testFormatRefusesExistingImage() throws Exception {
        assertCpmfs("format");
        assertNotEquals(0, cpmfs("format"));
        assertTrue(err.toString().contains("File already exists: " + image));
    }

    @Test
    public void testCopyNeedsOneSideInCpm() throws Exception {
        assertCpmfs("format");
        assertNotEquals(0, cpmfs("cp", "a", "b"));
        assertTrue(err.toString().contains("cpm://"));
    }

    @Test
    public void testUnknownFormatFails() {
        assertNotEquals(0, run("-F", CATALOG, "-f", "unknown", "-i", image.toString(), "cpmfs", "ls"));
        assertTrue(err.toString().contains("Unknown CP/M disk format: unknown"));
    }

    @Test
    public void testReadOnlyCommandsDoNotChangeTheImage() throws Exception {
        assertCpmfs("format");
        assertTrue(image.toFile().setWritable(false));
        assertCpmfs("ls");
        assertCpmfs("info");
    }
}
