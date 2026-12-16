/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.loaders;

import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.bytemem.RangeTree;
import net.emustudio.plugins.memory.bytemem.TestMemoryContextFactory;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class MemoryImageLoaderTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static List<List<Integer>> recordChanges(MemoryContext<?> memory) {
        List<List<Integer>> changes = new ArrayList<>();
        memory.addMemoryListener(new MemoryContext.MemoryListener() {
            @Override
            public void memoryContentChanged(int from, int to) {
                changes.add(List.of(from, to));
            }

            @Override
            public void memorySizeChanged() {
            }
        });
        return changes;
    }

    @Test
    public void binaryAndCompiledBlocksSkipTheSameNegativeAddresses() throws IOException {
        ByteMemoryContext fileMemory = TestMemoryContextFactory.create(4, 2, 4);
        ByteMemoryContext compiledMemory = TestMemoryContextFactory.create(4, 2, 4);
        compiledMemory.selectBank(1);
        byte[] bytes = {1, 2, 3};
        Path file = Files.write(folder.newFile("crosses-zero.bin").toPath(), bytes);
        ByteCode program = new ByteCode(-1, bytes);

        MemoryImageLoader.load(file, fileMemory, MemoryImageLoader.MemoryBank.of(1, -1));
        MemoryImageLoader.load(program, compiledMemory);

        List<Byte> expected = List.of((byte) 2, (byte) 3, (byte) 0, (byte) 0);
        assertEquals(expected, List.of(fileMemory.read(0, 4)));
        assertEquals(expected, List.of(compiledMemory.read(0, 4)));
    }

    @Test
    public void everyFormatRestoresBankOnFileFailure() {
        for (String extension : List.of("bin", "hex", "tap", "tzx", "unknown")) {
            ByteMemoryContext memory = TestMemoryContextFactory.create(16, 4, 16);
            memory.selectBank(3);
            Path missing = folder.getRoot().toPath().resolve("image." + extension);

            assertThrows(IOException.class, () -> MemoryImageLoader.load(
                    missing, memory, MemoryImageLoader.MemoryBank.of(1, 0)));

            assertEquals(extension, 3, memory.getSelectedBank());
        }
    }

    @Test
    public void fileWritesValidBytesAcrossTheBankBoundaryAndSkipsRomAndOverflow() throws IOException {
        ByteMemoryContext memory = TestMemoryContextFactory.create(8, 2, 4);
        memory.write(4, (byte) 0x70);
        memory.setReadOnly(new RangeTree.Range(4, 4));
        Path file = Files.write(folder.newFile("image.bin").toPath(), new byte[]{1, 2, 3, 4, 5, 6});
        List<List<Integer>> changes = recordChanges(memory);

        MemoryImageLoader.load(file, memory, MemoryImageLoader.MemoryBank.of(1, 3));

        assertEquals(List.of(List.of(3, 7)), changes);
        assertEquals(1, memory.getSelectedBank());
        assertEquals(Byte.valueOf((byte) 0), memory.readBank(3, 0));
        assertEquals(Byte.valueOf((byte) 1), memory.readBank(3, 1));
        assertEquals(Byte.valueOf((byte) 0x70), memory.read(4));
        assertEquals(Byte.valueOf((byte) 3), memory.readBank(5, 0));
        assertEquals(Byte.valueOf((byte) 5), memory.readBank(7, 0));
        assertEquals(Byte.valueOf((byte) 0), memory.read(0));
    }

    @Test
    public void compiledBlocksWriteOnlyValidAddressesInTheCurrentBankAndCommonMemory() {
        ByteMemoryContext memory = TestMemoryContextFactory.create(8, 2, 4);
        memory.selectBank(1);
        memory.write(4, (byte) 0x70);
        memory.setReadOnly(new RangeTree.Range(4, 4));
        ByteCode program = new ByteCode(List.of(
                new ByteBlock(-1, new byte[]{9, 8}),
                new ByteBlock(3, new byte[]{1, 2, 3, 4, 5, 6})));
        List<List<Integer>> changes = recordChanges(memory);

        MemoryImageLoader.load(program, memory);

        assertEquals(List.of(List.of(0, 0), List.of(3, 7)), changes);
        assertEquals(1, memory.getSelectedBank());
        assertEquals(Byte.valueOf((byte) 8), memory.readBank(0, 1));
        assertEquals(Byte.valueOf((byte) 0), memory.readBank(3, 0));
        assertEquals(Byte.valueOf((byte) 1), memory.readBank(3, 1));
        assertEquals(Byte.valueOf((byte) 0x70), memory.read(4));
        assertEquals(Byte.valueOf((byte) 3), memory.readBank(5, 0));
        assertEquals(Byte.valueOf((byte) 5), memory.readBank(7, 0));
    }

    @Test
    public void replacementClearsWritableCellsAcrossBanksAndPreservesRom() {
        ByteMemoryContext memory = TestMemoryContextFactory.create(4, 2, 4);
        memory.write(0, new Byte[]{1, 2, 3, 4});
        memory.selectBank(1);
        memory.write(0, new Byte[]{11, 12, 13, 14});
        memory.setReadOnly(new RangeTree.Range(2, 2));
        ByteCode program = ByteCode.replacing(Map.of(0, (byte) 42, 2, (byte) 43));

        MemoryImageLoader.load(program, memory);

        assertEquals(List.of((byte) 42, (byte) 0, (byte) 13, (byte) 0), List.of(memory.read(0, 4)));
        assertEquals(Byte.valueOf((byte) 0), memory.readBank(1, 0));
        assertEquals(Byte.valueOf((byte) 3), memory.readBank(2, 0));
    }
}
