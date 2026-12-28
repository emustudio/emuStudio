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
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

import static net.emustudio.plugins.memory.ssem.MemoryContextImpl.LINES;
import static net.emustudio.plugins.memory.ssem.MemoryContextImpl.NUMBER_OF_CELLS;

/**
 * Programs in the memory, and their files.
 * <p>
 * A memory image ({@code .bssem}) has the start line as a 32-bit big-endian number, followed by the lines of the
 * memory, 4 bytes each. The CPU executes the line after the start line first.
 */
@ThreadSafe
public class MemoryImage {
    public static final FileType IMAGE = new FileType("SSEM memory image", "bssem");
    public static final FileType TEXT = new FileType("Human-readable dump", "txt");
    public static final List<FileType> DUMP_TYPES = List.of(TEXT, IMAGE);

    private final MemoryContextImpl memory;
    private volatile int startLine;

    public MemoryImage(MemoryContextImpl memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Returns the start line of the last loaded program.
     *
     * @return start line; 0 if no program was loaded
     */
    public int getStartLine() {
        return startLine;
    }

    /**
     * Returns the address of the first instruction of the last loaded program.
     *
     * @return address of the line after the start line
     */
    public int getEntryPoint() {
        return ((startLine + 1) % LINES) * 4;
    }

    /**
     * Tells whether a compiled program fits in the memory.
     *
     * @param program compiled program
     * @return true if all its bytes have an address in the memory
     */
    public static boolean fits(ByteCode program) {
        for (ByteCode.Block block : program.getBlocks()) {
            int address = block.getAddress();
            if (address < 0 || address > NUMBER_OF_CELLS - block.getData().length) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes a compiled program into the memory.
     *
     * @param program    compiled program
     * @param entryPoint address of the first instruction; the start line is the line before it
     * @throws IOException if the program does not fit in the memory
     */
    public void load(ByteCode program, OptionalInt entryPoint) throws IOException {
        if (!fits(program)) {
            throw new IOException("The program does not fit in the memory of " + NUMBER_OF_CELLS + " bytes");
        }
        for (ByteCode.Block block : program.getBlocks()) {
            memory.write(block.getAddress(), Numbers.nativeBytesToBytes(block.getData()));
        }
        startLine = (Math.floorDiv(entryPoint.orElse(4), 4) + LINES - 1) % LINES;
    }

    /**
     * Writes a memory image into the memory.
     *
     * @param file memory image
     * @throws IOException if the file cannot be read or it is not a memory image
     */
    public void load(Path file) throws IOException {
        byte[] content = Files.readAllBytes(file);
        if (content.length < 4 || content.length > 4 + NUMBER_OF_CELLS) {
            throw new IOException("It is not an SSEM memory image, it has " + content.length + " bytes");
        }
        int line = ByteBuffer.wrap(content).getInt();
        if (line < 0 || line >= LINES) {
            throw new IOException("It is not an SSEM memory image, the start line is " + line);
        }
        memory.write(0, Numbers.nativeBytesToBytes(Arrays.copyOfRange(content, 4, content.length)));
        startLine = line;
    }

    /**
     * Saves the memory as a memory image, with the start line of the last loaded program.
     *
     * @param file file
     * @throws IOException if the file cannot be written
     */
    public void dumpImage(Path file) throws IOException {
        ByteBuffer content = ByteBuffer.allocate(4 + NUMBER_OF_CELLS);
        content.putInt(startLine);
        for (int address = 0; address < NUMBER_OF_CELLS; address++) {
            content.put(memory.peek(address));
        }
        Files.write(file, content.array());
    }

    /**
     * Saves the memory as text. Each line of the memory is a line of 4 hexadecimal bytes.
     *
     * @param file file
     * @throws IOException if the file cannot be written
     */
    public void dumpText(Path file) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (int line = 0; line < LINES; line++) {
                writer.write(String.format("0x%02X, 0x%02X, 0x%02X, 0x%02X\n",
                        memory.peek(line * 4), memory.peek(line * 4 + 1),
                        memory.peek(line * 4 + 2), memory.peek(line * 4 + 3)));
            }
        }
    }

    /**
     * Saves the memory; the format depends on the extension of the file.
     *
     * @param file file; {@code .txt} for a text dump, otherwise a memory image
     * @throws IOException if the file cannot be written
     */
    public void dump(Path file) throws IOException {
        if (TEXT.matches(file)) {
            dumpText(file);
        } else {
            dumpImage(file);
        }
    }
}
