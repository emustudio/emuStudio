/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.cmdline;

import net.emustudio.emulib.io.IntelHEX;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class RunnerTest {
    private static final String CATALOG = "src/main/files/config/88-floppy/cpm-formats.yaml";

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
        return cpmfsOf("cpm2-simh", args);
    }

    private int cpmfsOf(String format, String... args) {
        String[] all = new String[args.length + 7];
        all[0] = "-F";
        all[1] = CATALOG;
        all[2] = "-f";
        all[3] = format;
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
    public void testDerampFormatsPlaceRecordsAsTheirBios() throws Exception {
        assertSecondRecordAt("cpm3-altair8-deramp", (3 * 32 + 8) * 137 + 3);
        Files.delete(image);
        assertSecondRecordAt("cpm2-altair-minidisk-deramp", (4 * 16 + 3) * 137 + 7);
    }

    private void assertSecondRecordAt(String format, int offset) throws Exception {
        byte[] content = new byte[20 * 1024]; // needs two directory entries
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i / 128 + i);
        }
        Path file = Files.write(folder.getRoot().toPath().resolve("prog.com"), content);

        assertEquals(0, cpmfsOf(format, "format"));
        assertEquals(0, cpmfsOf(format, "cp", file.toString(), "."));
        Path copied = folder.getRoot().toPath().resolve(format);
        assertEquals(0, cpmfsOf(format, "cp", "cpm://PROG.COM", copied.toString()));

        assertArrayEquals(content, Files.readAllBytes(copied));
        assertArrayEquals(
                Arrays.copyOfRange(content, 128, 256),
                Arrays.copyOfRange(Files.readAllBytes(image), offset, offset + 128)
        );
    }

    @Test
    public void testDefaultFormatReadsBundledCpmDisk() throws Exception {
        Path media = Path.of("../../../application/src/main/files/media/altair8800");
        Files.copy(media.resolve("cpm22/cpm22.dsk"), image);

        Path copied = folder.getRoot().toPath().resolve("zexall.com");
        assertCpmfs("cp", "cpm://ZEXALL.COM", copied.toString());

        assertArrayEquals(Files.readAllBytes(media.resolve("zexall/zexall.com")), Files.readAllBytes(copied));
    }

    @Test
    public void testSysgenPlacesSystemWhereBootLoaderReadsIt() throws Exception {
        Path cpm = Files.write(folder.getRoot().toPath().resolve("cpm.sys"), filled(0x1600 + 256, 0x22));
        assertCpmfs("format");
        assertCpmfs("cp", cpm.toString(), ".");
        byte[] before = Files.readAllBytes(image);

        assertCpmfs("sysgen", hex("boot.hex", 0, 128, 0x11).toString(), cpm.toString(),
                hex("bios.hex", 0xF200, 129, 0x33).toString());

        byte[] after = Files.readAllBytes(image);
        assertSector(after, 0, 8, 0x11);
        assertSector(after, 0, 10, 0);
        assertSector(after, 1, 0, 0x22);
        assertSector(after, 1, 1, 0x22);
        assertSector(after, 2, 22, 0x22);
        assertSector(after, 2, 24, 0x33);
        assertEquals(0x33, after[(2 * 32 + 26) * 137 + 3]);
        assertEquals(0, after[(2 * 32 + 26) * 137 + 4]);

        int dataTracks = 6 * 32 * 137;
        assertArrayEquals(
                Arrays.copyOfRange(before, dataTracks, before.length),
                Arrays.copyOfRange(after, dataTracks, after.length)
        );
    }

    @Test
    public void testSysgenRefusesFormatWithoutRoomForSystem() throws Exception {
        assertEquals(0, cpmfsOf("cpm3-altair8-deramp", "format"));
        assertSysgenFails("cpm3-altair8-deramp", 128, "cannot hold the system");
    }

    @Test
    public void testSysgenRefusesTooBigBootSector() throws Exception {
        assertCpmfs("format");
        assertSysgenFails("cpm2-simh", 0xE01, "does not fit in the system tracks");
    }

    private void assertSysgenFails(String format, int bootSize, String message) throws Exception {
        byte[] before = Files.readAllBytes(image);
        Path cpm = Files.write(folder.getRoot().toPath().resolve("cpm.sys"), filled(0x1600, 0x22));

        assertNotEquals(0, cpmfsOf(format, "sysgen", hex("boot.hex", 0, bootSize, 0x11).toString(), cpm.toString(),
                hex("bios.hex", 0xF200, 128, 0x33).toString()));

        assertTrue(err.toString(), err.toString().contains(message));
        assertArrayEquals(before, Files.readAllBytes(image));
    }

    private Path hex(String name, int address, int size, int value) throws Exception {
        IntelHEX hex = new IntelHEX();
        hex.setNextAddress(address);
        hex.add(filled(size, value));
        Path file = folder.getRoot().toPath().resolve(name);
        hex.generate(file);
        return file;
    }

    private static byte[] filled(int size, int value) {
        byte[] data = new byte[size];
        Arrays.fill(data, (byte) value);
        return data;
    }

    private static void assertSector(byte[] image, int track, int sector, int value) {
        byte[] expected = new byte[137];
        expected[0] = (byte) (track | 0x80);
        expected[1] = (byte) sector;
        Arrays.fill(expected, 3, 131, (byte) value);
        expected[131] = (byte) 0xFF;
        expected[132] = (byte) (128 * value);
        int offset = (track * 32 + sector) * 137;
        assertArrayEquals(expected, Arrays.copyOfRange(image, offset, offset + 137));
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
