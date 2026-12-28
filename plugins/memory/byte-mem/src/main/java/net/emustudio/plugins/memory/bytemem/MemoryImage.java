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
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.io.FileLoader;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static net.emustudio.plugins.memory.bytemem.MemoryContextImpl.SIZE;

/**
 * Memory images and compiled programs, which are written into the memory, and dumps of the memory.
 */
@ThreadSafe
public class MemoryImage {
    public static final FileType INTEL_HEX = new FileType("Intel HEX image", "hex");
    public static final FileType BINARY = new FileType("Binary image", FileLoader.Format.BIN.getExtensions().toArray(new String[0]));
    public static final FileType TEXT = new FileType("Human-readable dump", "txt");
    public static final List<FileType> IMAGE_TYPES = List.of(INTEL_HEX, BINARY);
    public static final List<FileType> DUMP_TYPES = List.of(INTEL_HEX, BINARY, TEXT);

    private static final int TEXT_LINE = 16;

    private final MemoryContextImpl memory;

    public MemoryImage(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Tells whether an image has its own addresses. Other images are binary, and they are loaded at a given address.
     *
     * @param file image
     * @return true for Intel HEX
     */
    public static boolean hasAddresses(Path file) {
        return FileLoader.Format.fromPath(file).orElse(FileLoader.Format.BIN) == FileLoader.Format.HEX;
    }

    /**
     * Writes an image into a bank, including ROM. A binary image is written at the given address; an Intel HEX image at
     * its own addresses.
     *
     * @param file    image; Intel HEX if the extension is {@code .hex}, otherwise binary
     * @param bank    bank
     * @param address address of a binary image
     * @throws IOException if the image cannot be read, or it does not fit in the memory; nothing is written then
     */
    public void load(Path file, int bank, int address) throws IOException {
        FileLoader.Format format = FileLoader.Format.fromPath(file).orElse(FileLoader.Format.BIN);
        if (format.isTape()) {
            throw new IOException("A tape cannot be loaded into the memory");
        }
        if (bank < 0 || bank >= memory.getBanksCount()) {
            throw new IOException("Bank " + bank + " does not exist (0 - " + (memory.getBanksCount() - 1) + ")");
        }
        List<Chunk> chunks = new ArrayList<>();
        FileLoader.load(file, format, block -> {
            Chunk chunk = new Chunk(block.getAddress().orElse(address), block.getData());
            if (!chunk.fits()) {
                throw new IOException("The image does not fit in the memory: it has " + chunk.data.length
                        + " bytes at " + Numbers.formatHex(chunk.address, 32));
            }
            chunks.add(chunk);
        });
        write(bank, chunks);
    }

    /**
     * Tells whether a compiled program fits in the memory.
     *
     * @param program compiled program
     * @return true if all its bytes have an address in the memory
     */
    public static boolean fits(ByteCode program) {
        for (ByteCode.Block block : program.getBlocks()) {
            if (!new Chunk(block.getAddress(), block.getData()).fits()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes a compiled program into the selected bank. Later blocks overwrite earlier ones, and so do later programs.
     *
     * @param program compiled program
     * @throws IOException if the program does not fit in the memory or it would overwrite ROM; nothing is written then
     */
    public void load(ByteCode program) throws IOException {
        List<Chunk> chunks = new ArrayList<>();
        for (ByteCode.Block block : program.getBlocks()) {
            Chunk chunk = new Chunk(block.getAddress(), block.getData());
            if (!chunk.fits()) {
                throw new IOException("The program does not fit in the memory of " + SIZE + " bytes");
            }
            for (int address = chunk.address; address < chunk.address + chunk.data.length; address++) {
                if (memory.isReadOnly(address)) {
                    throw new IOException("The program would overwrite ROM at " + Numbers.formatHex(address, 16));
                }
            }
            chunks.add(chunk);
        }
        write(memory.getSelectedBank(), chunks);
    }

    /**
     * Saves a bank as the CPU would see it if the bank was selected. The format depends on the extension of the file.
     *
     * @param file file; {@code .hex} for Intel HEX, {@code .txt} for text, otherwise binary
     * @param bank bank
     * @throws IOException if the file cannot be written
     */
    public void dump(Path file, int bank) throws IOException {
        byte[] cells = new byte[SIZE];
        for (int address = 0; address < SIZE; address++) {
            cells[address] = memory.peekBank(bank, address);
        }
        if (INTEL_HEX.matches(file)) {
            IntelHEX hex = new IntelHEX();
            hex.add(cells);
            hex.generate(file);
        } else if (TEXT.matches(file)) {
            dumpText(file, cells);
        } else {
            Files.write(file, cells);
        }
    }

    private void write(int bank, List<Chunk> chunks) {
        for (Chunk chunk : chunks) {
            memory.writeImage(bank, chunk.address, chunk.data);
        }
    }

    private static void dumpText(Path file, byte[] cells) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            StringBuilder line = new StringBuilder();
            for (int address = 0; address < SIZE; address += TEXT_LINE) {
                line.setLength(0);
                line.append(Numbers.formatHexDigits(address, 16)).append(": ");
                for (int i = 0; i < TEXT_LINE; i++) {
                    line.append(Numbers.formatHexDigits(cells[address + i], 8)).append(' ');
                }
                line.append(' ');
                for (int i = 0; i < TEXT_LINE; i++) {
                    line.append(Numbers.formatChar(cells[address + i]));
                }
                writer.write(line.append('\n').toString());
            }
        }
    }

    private static final class Chunk {
        private final int address;
        private final byte[] data;

        private Chunk(int address, byte[] data) {
            this.address = address;
            this.data = data;
        }

        private boolean fits() {
            return address >= 0 && address <= SIZE - data.length;
        }
    }
}
