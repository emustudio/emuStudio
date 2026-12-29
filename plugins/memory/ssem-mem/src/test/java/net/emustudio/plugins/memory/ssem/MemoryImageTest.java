/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.plugin.compiler.ByteCode;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

import static org.junit.Assert.*;

public class MemoryImageTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final MemoryContextImpl memory = new MemoryContextImpl();
    private final MemoryImage image = new MemoryImage(memory);

    private void fillMemory() {
        for (int i = 0; i < MemoryContextImpl.NUMBER_OF_CELLS; i++) {
            memory.write(i, (byte) i);
        }
    }

    private Path writeImage(int startLine, int bytes) throws IOException {
        ByteBuffer content = ByteBuffer.allocate(4 + bytes);
        content.putInt(startLine);
        for (int i = 0; i < bytes; i++) {
            content.put((byte) (i + 1));
        }
        Path file = folder.getRoot().toPath().resolve("image.bssem");
        Files.write(file, content.array());
        return file;
    }

    @Test
    public void testLoadImage() throws IOException {
        image.load(writeImage(7, 128));

        assertEquals(7, image.getStartLine());
        assertEquals(8 * 4, image.getEntryPoint());
        for (int i = 0; i < 128; i++) {
            assertEquals((byte) (i + 1), (byte) memory.peek(i));
        }
    }

    @Test
    public void testLoadTooBigImageFails() throws IOException {
        Path file = writeImage(0, 129);
        assertThrows(IOException.class, () -> image.load(file));
        assertEquals(0, (byte) memory.peek(0));
    }

    @Test
    public void testLoadImageWithInvalidStartLineFails() throws IOException {
        Path file = writeImage(32, 128);
        assertThrows(IOException.class, () -> image.load(file));
    }

    @Test
    public void testEntryPointOfLastLineWrapsAround() throws IOException {
        image.load(writeImage(31, 0));

        assertEquals(0, image.getEntryPoint());
    }

    @Test
    public void testLoadProgramRemembersTheLineBeforeTheEntryPoint() throws IOException {
        ByteCode program = new ByteCode(List.of(new ByteCode.Block(8, new byte[]{1, 2, 3, 4})));

        image.load(program, OptionalInt.of(3 * 4));

        assertEquals(2, image.getStartLine());
        assertArrayEquals(new Byte[]{0, 1, 2, 3, 4, 0}, memory.read(7, 6));
    }

    @Test
    public void testLoadProgramAtLineZero() throws IOException {
        image.load(new ByteCode(List.of(new ByteCode.Block(0, new byte[]{1}))), OptionalInt.of(0));

        assertEquals(31, image.getStartLine());
        assertEquals(0, image.getEntryPoint());
    }

    @Test
    public void testProgramOutOfMemoryDoesNotFit() {
        ByteCode program = new ByteCode(List.of(new ByteCode.Block(127, new byte[]{1, 2})));

        assertFalse(MemoryImage.fits(program));
        assertThrows(IOException.class, () -> image.load(program, OptionalInt.empty()));
    }

    @Test
    public void testHumanReadableDump() throws IOException {
        fillMemory();
        Path output = folder.getRoot().toPath().resolve("dump.txt");

        image.dump(output);

        List<String> lines = Files.readAllLines(output, StandardCharsets.UTF_8);
        assertEquals(32, lines.size());
        assertEquals("0x00, 0x01, 0x02, 0x03", lines.get(0));
        assertEquals("0x7C, 0x7D, 0x7E, 0x7F", lines.get(31));
    }

    @Test
    public void testImageDumpCanBeLoaded() throws IOException {
        fillMemory();
        image.load(new ByteCode(List.of(new ByteCode.Block(0, new byte[]{0}))), OptionalInt.of(5 * 4));
        Path output = folder.getRoot().toPath().resolve("dump.bssem");

        image.dump(output);

        ByteBuffer content = ByteBuffer.wrap(Files.readAllBytes(output));
        assertEquals(4 + 128, content.capacity());
        assertEquals(4, content.getInt());

        MemoryContextImpl other = new MemoryContextImpl();
        MemoryImage otherImage = new MemoryImage(other);
        otherImage.load(output);
        assertEquals(4, otherImage.getStartLine());
        assertArrayEquals(memory.read(0, 128), other.read(0, 128));
    }
}
