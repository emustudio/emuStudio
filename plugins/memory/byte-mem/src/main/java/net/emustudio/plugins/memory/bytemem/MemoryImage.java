/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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

/**
 * Memory images and compiled programs, which are written into the memory, and dumps of the memory.
 */
@ThreadSafe
public class MemoryImage {
    public static final FileType INTEL_HEX = new FileType("Intel HEX image", "hex");
    public static final FileType BINARY = new FileType("Binary image", FileLoader.Format.BIN.getExtensions().toArray(new String[0]));
    public static final FileType TAPE = new FileType("ZX Spectrum tape", "tap", "tzx");
    public static final FileType TEXT = new FileType("Human-readable dump", "txt");
    public static final List<FileType> IMAGE_TYPES = List.of(INTEL_HEX, BINARY, TAPE);

    private static final List<FileType> DUMP_TYPES = List.of(INTEL_HEX, BINARY, TEXT);
    private static final List<FileType> LARGE_DUMP_TYPES = List.of(BINARY, TEXT);
    private static final int INTEL_HEX_SIZE = 0x10000;

    private static final int TEXT_LINE = 16;

    private final MemoryContextImpl memory;

    public MemoryImage(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * @return formats of a dump. Intel HEX has 16-bit addresses, so it is not offered if the memory is larger.
     */
    public List<FileType> getDumpTypes() {
        return memory.getSize() > INTEL_HEX_SIZE ? LARGE_DUMP_TYPES : DUMP_TYPES;
    }

    /**
     * Tells whether an image has its own addresses. Other images are binary, and they are loaded at a given address.
     *
     * @param file image
     * @return true for Intel HEX and tapes
     */
    public static boolean hasAddresses(Path file) {
        return formatOf(file) != FileLoader.Format.BIN;
    }

    /**
     * Writes an image into a bank, including ROM. A binary image is written at the given address; an Intel HEX image and
     * CODE files of a tape at their own addresses.
     *
     * @param file    image; Intel HEX if the extension is {@code .hex}, a ZX Spectrum tape if it is {@code .tap} or
     *                {@code .tzx}, otherwise binary
     * @param bank    bank
     * @param address address of a binary image
     * @throws IOException if the image cannot be read, or it does not fit in the memory; nothing is written then
     */
    public void load(Path file, int bank, int address) throws IOException {
        if (bank < 0 || bank >= memory.getBanksCount()) {
            throw new IOException("Bank " + bank + " does not exist (0 - " + (memory.getBanksCount() - 1) + ")");
        }
        List<Chunk> chunks = new ArrayList<>();
        TapeCode.Destination destination = (start, data) -> {
            Chunk chunk = new Chunk(start, data);
            if (!chunk.fits(memory.getSize())) {
                throw new IOException("The image does not fit in the memory: it has " + chunk.data.length
                        + " bytes at " + Numbers.formatHex(chunk.address, 32));
            }
            chunks.add(chunk);
        };
        FileLoader.Format format = formatOf(file);
        FileLoader.load(file, format, format.isTape()
                ? new TapeCode(destination)
                : block -> destination.add(block.getAddress().orElse(address), block.getData()));
        write(bank, chunks);
    }

    private static FileLoader.Format formatOf(Path file) {
        return FileLoader.Format.fromPath(file).orElse(FileLoader.Format.BIN);
    }

    /**
     * Tells whether a compiled program fits in the memory.
     *
     * @param program compiled program
     * @return true if all its bytes have an address in the memory
     */
    public boolean fits(ByteCode program) {
        for (ByteCode.Block block : program.getBlocks()) {
            if (!new Chunk(block.getAddress(), block.getData()).fits(memory.getSize())) {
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
            if (!chunk.fits(memory.getSize())) {
                throw new IOException("The program does not fit in the memory of " + memory.getSize() + " bytes");
            }
            for (int address = chunk.address; address < chunk.address + chunk.data.length; address++) {
                if (memory.isReadOnly(address)) {
                    throw new IOException("The program would overwrite ROM at " + memory.formatAddress(address));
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
        boolean intelHex = INTEL_HEX.matches(file);
        if (intelHex && memory.getSize() > INTEL_HEX_SIZE) {
            throw new IOException("Intel HEX can have only 64 kB; choose another format");
        }
        byte[] cells = new byte[memory.getSize()];
        for (int address = 0; address < cells.length; address++) {
            cells[address] = memory.peekBank(bank, address);
        }
        if (intelHex) {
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

    private void dumpText(Path file, byte[] cells) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            StringBuilder line = new StringBuilder();
            for (int address = 0; address < cells.length; address += TEXT_LINE) {
                line.setLength(0);
                line.append(Numbers.formatHexDigits(address, memory.getAddressBits())).append(": ");
                int end = Math.min(address + TEXT_LINE, cells.length);
                for (int i = address; i < address + TEXT_LINE; i++) {
                    line.append(i < end ? Numbers.formatHexDigits(cells[i], 8) : "  ").append(' ');
                }
                line.append(' ');
                for (int i = address; i < end; i++) {
                    line.append(Numbers.formatChar(cells[i]));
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

        private boolean fits(int memorySize) {
            return address >= 0 && address <= memorySize - data.length;
        }
    }
}
