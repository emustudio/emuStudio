/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.loaders;

import net.emustudio.plugins.memory.bytemem.TestMemoryContextFactory;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;

import static org.junit.Assert.assertEquals;

public class BinaryLoaderTest {
    @Rule
    public TemporaryFolder tmpFolder = new TemporaryFolder();

    private ByteMemoryContext memory;

    @Before
    public void setUp() {
        memory = TestMemoryContextFactory.create(65536, 2, 512);
    }

    @Test
    public void binaryFileWritesToTheSelectedBank() throws IOException {
        Path binFile = Files.write(tmpFolder.newFile("test.bin").toPath(), new byte[]{1, 2, 3, 4, 5});

        MemoryImageLoader.load(binFile, memory, MemoryImageLoader.MemoryBank.of(1, 0x100));

        assertEquals(1, memory.getSelectedBank());
        assertEquals(Byte.valueOf((byte) 0), memory.readBank(0x100, 0));
        assertEquals(Byte.valueOf((byte) 0x01), memory.read(0x100));
        assertEquals(Byte.valueOf((byte) 0x02), memory.read(0x101));
        assertEquals(Byte.valueOf((byte) 0x05), memory.read(0x104));
    }
}
