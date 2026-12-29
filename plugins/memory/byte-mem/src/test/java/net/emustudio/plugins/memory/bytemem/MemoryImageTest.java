/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class MemoryImageTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0x8000);
    private final MemoryImage image = new MemoryImage(memory);

    private Path binary(String name, byte... content) throws IOException {
        Path file = folder.getRoot().toPath().resolve(name);
        Files.write(file, content);
        return file;
    }

    private Path hex(int address, byte... content) throws IOException {
        IntelHEX hex = new IntelHEX();
        hex.setNextAddress(address);
        hex.add(content);
        Path file = folder.getRoot().toPath().resolve("image.hex");
        hex.generate(file);
        return file;
    }

    private static ByteCode program(int address, byte... content) {
        return new ByteCode(List.of(new ByteCode.Block(address, content)));
    }

    @Test
    public void testBinaryImageIsLoadedAtAddressOfBank() throws IOException {
        image.load(binary("boot.bin", (byte) 1, (byte) 2, (byte) 3), 1, 0x100);

        assertEquals(1, memory.peekBank(1, 0x100));
        assertEquals(3, memory.peekBank(1, 0x102));
        assertEquals(0, memory.peekBank(0, 0x100));
        assertEquals(0, memory.getSelectedBank());
    }

    @Test
    public void testImageWithUnknownExtensionIsBinary() throws IOException {
        image.load(binary("boot.img", (byte) 1), 0, 0x10);

        assertEquals(1, memory.peekBank(0, 0x10));
    }

    @Test
    public void testIntelHexImageIsLoadedAtItsAddresses() throws IOException {
        Path file = hex(0x9000, (byte) 0xC3, (byte) 0x00, (byte) 0x01);

        image.load(file, 1, 0x100);

        assertEquals((byte) 0xC3, memory.peekBank(0, 0x9000));
        assertEquals(1, memory.peekBank(0, 0x9002));
        assertEquals(0, memory.peekBank(1, 0x100));
        assertTrue(MemoryImage.hasAddresses(file));
        assertFalse(MemoryImage.hasAddresses(Path.of("boot.rom")));
    }

    @Test
    public void testImageOverwritesRom() throws IOException {
        memory.setReadOnly(new AddressRange(0xF800, 0xFFFF), true);

        image.load(binary("boot.rom", (byte) 0x31, (byte) 0x32), 0, 0xF800);

        assertEquals(0x31, memory.peekBank(0, 0xF800));
        assertEquals(0x32, memory.peekBank(0, 0xF801));
    }

    @Test
    public void testImageWhichDoesNotFitIsNotLoaded() throws IOException {
        Path file = binary("big.bin", (byte) 1, (byte) 2, (byte) 3);

        assertThrows(IOException.class, () -> image.load(file, 0, 0xFFFE));
        assertEquals(0, memory.peekBank(0, 0xFFFE));
    }

    @Test
    public void testImageOfMissingBankIsNotLoaded() throws IOException {
        Path file = binary("boot.bin", (byte) 1);

        assertThrows(IOException.class, () -> image.load(file, 2, 0));
    }

    @Test
    public void testProgramIsLoadedIntoSelectedBank() throws IOException {
        memory.selectBank(1);

        image.load(program(0x100, (byte) 1, (byte) 2));

        assertEquals(1, memory.peekBank(1, 0x100));
        assertEquals(0, memory.peekBank(0, 0x100));
    }

    @Test
    public void testOverlappingProgramsOverwriteEarlierBytes() throws IOException {
        image.load(program(0x100, (byte) 1, (byte) 2, (byte) 3, (byte) 4));
        image.load(new ByteCode(List.of(
                new ByteCode.Block(0x102, new byte[]{9, 9, 9}),
                new ByteCode.Block(0x104, new byte[]{8})
        )));

        assertArrayEquals(new Byte[]{1, 2, 9, 9, 8}, memory.read(0x100, 5));
    }

    @Test
    public void testProgramOverwritingRomIsNotLoaded() {
        memory.setReadOnly(new AddressRange(0x103, 0x103), true);
        ByteCode program = new ByteCode(List.of(
                new ByteCode.Block(0, new byte[]{1}),
                new ByteCode.Block(0x100, new byte[]{1, 2, 3, 4})
        ));

        IOException e = assertThrows(IOException.class, () -> image.load(program));

        assertTrue(e.getMessage(), e.getMessage().contains("0x0103"));
        assertEquals(0, (byte) memory.read(0));
        assertEquals(0, (byte) memory.read(0x100));
    }

    @Test
    public void testProgramOutOfMemoryDoesNotFit() {
        assertTrue(image.fits(program(0xFFFE, (byte) 1, (byte) 2)));
        assertFalse(image.fits(program(0xFFFE, (byte) 1, (byte) 2, (byte) 3)));
        assertThrows(IOException.class, () -> image.load(program(0xFFFF, (byte) 1, (byte) 2)));
    }

    @Test
    public void testLargeMemoryIsDumpedWithoutIntelHex() throws IOException {
        MemoryContextImpl large = new MemoryContextImpl(0x100000, 1, 0);
        MemoryImage largeImage = new MemoryImage(large);
        largeImage.load(program(0xFFFFE, (byte) 1, (byte) 2));
        Path file = folder.getRoot().toPath().resolve("dump.bin");
        Path text = folder.getRoot().toPath().resolve("dump.txt");

        largeImage.dump(file, 0);
        largeImage.dump(text, 0);

        assertEquals(0x100000, Files.size(file));
        assertEquals(2, Files.readAllBytes(file)[0xFFFFF]);
        assertTrue(Files.readString(text).contains("FFFF0"));
        assertFalse(largeImage.getDumpTypes().stream().anyMatch(type -> type.matches(Path.of("dump.hex"))));
        assertThrows(IOException.class, () -> largeImage.dump(folder.getRoot().toPath().resolve("dump.hex"), 0));
    }

    @Test
    public void testIntelHexDumpCanBeLoadedBack() throws IOException {
        memory.writeImage(1, 0x10, new byte[]{1, 2});
        memory.writeImage(0, 0xFFFF, new byte[]{3});
        Path file = folder.getRoot().toPath().resolve("dump.hex");

        image.dump(file, 1);
        MemoryContextImpl copy = new MemoryContextImpl(1, 0);
        new MemoryImage(copy).load(file, 0, 0);

        assertArrayEquals(new Byte[]{1, 2}, copy.read(0x10, 2));
        assertEquals(3, (byte) copy.read(0xFFFF));
    }

    @Test
    public void testBinaryDumpHasAllAddressesOfBank() throws IOException {
        memory.writeImage(1, 0, new byte[]{1});
        memory.writeImage(1, 0xFFFF, new byte[]{2});
        Path file = folder.getRoot().toPath().resolve("dump.bin");

        image.dump(file, 1);

        byte[] content = Files.readAllBytes(file);
        assertEquals(0x10000, content.length);
        assertEquals(1, content[0]);
        assertEquals(2, content[0xFFFF]);
    }

    @Test
    public void testTextDumpHasRowsOf16Bytes() throws IOException {
        memory.writeImage(0, 0x10, "Hello".getBytes(StandardCharsets.US_ASCII));
        Path file = folder.getRoot().toPath().resolve("dump.txt");

        image.dump(file, 0);

        List<String> lines = Files.readAllLines(file);
        assertEquals(0x1000, lines.size());
        assertEquals("0010: 48 65 6C 6C 6F 00 00 00 00 00 00 00 00 00 00 00  Hello...........", lines.get(1));
    }

    @Test
    public void testTextDumpEndsWithMemory() throws IOException {
        MemoryContextImpl small = new MemoryContextImpl(18, 1, 0);
        small.writeImage(0, 16, "Hi".getBytes(StandardCharsets.US_ASCII));
        Path file = folder.getRoot().toPath().resolve("dump.txt");

        new MemoryImage(small).dump(file, 0);

        List<String> lines = Files.readAllLines(file);
        assertEquals(2, lines.size());
        assertEquals(lines.get(0).length() - 14, lines.get(1).length());
        assertTrue(lines.get(1), lines.get(1).startsWith("0010: 48 69  "));
        assertTrue(lines.get(1), lines.get(1).endsWith("  Hi"));
    }
}
