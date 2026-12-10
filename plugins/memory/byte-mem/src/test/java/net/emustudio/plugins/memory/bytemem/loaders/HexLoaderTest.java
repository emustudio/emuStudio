/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.loaders;

import net.emustudio.plugins.memory.bytemem.TestMemoryContextFactory;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class HexLoaderTest {

    @Rule
    public TemporaryFolder tmpFolder = new TemporaryFolder();

    private ByteMemoryContext memory;

    @Before
    public void setUp() {
        memory = TestMemoryContextFactory.create(65536, 4, 65536);
    }

    private File createHexFile(String name, String... lines) throws IOException {
        File hexFile = tmpFolder.newFile(name);
        try (FileWriter writer = new FileWriter(hexFile)) {
            for (String line : lines) {
                writer.write(line + "\n");
            }
        }
        return hexFile;
    }

    @Test
    public void testIsMemoryAddressAware() {
        assertFalse(MemoryImageLoader.requiresLoadAddress(MemoryImageLoader.formatOf(java.nio.file.Path.of("file.hex"))));
    }

    @Test
    public void testLoadValidHexFile() throws IOException {
        // :03000000010203F7 = 3 bytes at address 0x0000: 01 02 03
        // :00000001FF = EOF
        File hexFile = createHexFile("valid.hex",
                ":03000000010203F7",
                ":00000001FF");

        MemoryImageLoader.load(hexFile.toPath(), memory, MemoryImageLoader.MemoryBank.of(0, 0));

        assertEquals(Byte.valueOf((byte) 0x01), memory.read(0));
        assertEquals(Byte.valueOf((byte) 0x02), memory.read(1));
        assertEquals(Byte.valueOf((byte) 0x03), memory.read(2));
    }

    @Test
    public void testLoadSelectsBank() throws IOException {
        File hexFile = createHexFile("bank.hex",
                ":0100000041BE",
                ":00000001FF");

        MemoryImageLoader.load(hexFile.toPath(), memory, MemoryImageLoader.MemoryBank.of(2, 0));

        assertEquals(2, memory.getSelectedBank());
    }

    @Test
    public void testLoadRestoresBankOnError() throws IOException {
        memory.selectBank(3);
        File hexFile = tmpFolder.newFile("bad.hex");
        // Write invalid content that will cause IOException during parsing
        try (FileWriter writer = new FileWriter(hexFile)) {
            writer.write("not a hex file\n");
        }

        assertThrows(IOException.class, () -> MemoryImageLoader.load(
                hexFile.toPath(), memory, MemoryImageLoader.MemoryBank.of(1, 0)));

        assertEquals(3, memory.getSelectedBank());
    }

    @Test(expected = IOException.class)
    public void testLoadNonExistentFileThrows() throws IOException {
        MemoryImageLoader.load(Path.of("/nonexistent/file.hex"), memory, MemoryImageLoader.MemoryBank.of(0, 0));
    }

    @Test
    public void testLoadHexFileAtNonZeroAddress() throws IOException {
        // :0200100041426B = 2 bytes at address 0x0010: 41 42
        // :00000001FF = EOF
        File hexFile = createHexFile("offset.hex",
                ":0200100041426B",
                ":00000001FF");

        MemoryImageLoader.load(hexFile.toPath(), memory, MemoryImageLoader.MemoryBank.of(0, 0));

        assertEquals(Byte.valueOf((byte) 0x41), memory.read(0x10));
        assertEquals(Byte.valueOf((byte) 0x42), memory.read(0x11));
    }
}

