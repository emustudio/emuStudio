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
package net.emustudio.plugins.memory.rasp.api;

import net.emustudio.emulib.io.FileType;
import net.jcip.annotations.Immutable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * A compiled RASP program: the cells which it sets, labels, the numbers of the input tape and the address of the first
 * instruction.
 * <p>
 * The compiler publishes it, and the memory loads it. It is saved as a program image ({@code .brasp}).
 */
@Immutable
public final class RaspProgram {
    public static final FileType IMAGE = new FileType("RASP program image", "brasp");

    private static final int MAGIC = 0x42525350; // "BRSP"
    private static final int VERSION = 1;

    private final SortedMap<Integer, Integer> cells;
    private final List<RaspLabel> labels;
    private final List<Integer> inputs;
    private final int entryPoint;

    /**
     * Creates a program.
     *
     * @param cells      values of the cells by their addresses; other cells are 0
     * @param labels     labels
     * @param inputs     numbers of the input tape; empty if the program does not say
     * @param entryPoint address of the first instruction
     * @throws IllegalArgumentException if an address is out of the memory
     */
    public RaspProgram(Map<Integer, Integer> cells, List<RaspLabel> labels, List<Integer> inputs, int entryPoint) {
        for (int address : cells.keySet()) {
            checkAddress(address);
        }
        checkAddress(entryPoint);
        this.cells = Collections.unmodifiableSortedMap(new TreeMap<>(cells));
        this.labels = List.copyOf(labels);
        this.inputs = List.copyOf(inputs);
        this.entryPoint = entryPoint;
    }

    public SortedMap<Integer, Integer> getCells() {
        return cells;
    }

    public List<RaspLabel> getLabels() {
        return labels;
    }

    /**
     * Returns the numbers which the program wants on the input tape.
     *
     * @return the numbers; empty if the program does not say
     */
    public List<Integer> getInputs() {
        return inputs;
    }

    public int getEntryPoint() {
        return entryPoint;
    }

    /**
     * Saves the program as a program image.
     *
     * @param file the file
     * @throws IOException if the file cannot be written
     */
    public void save(Path file) throws IOException {
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeInt(entryPoint);
            output.writeInt(inputs.size());
            for (int input : inputs) {
                output.writeInt(input);
            }
            output.writeInt(labels.size());
            for (RaspLabel label : labels) {
                output.writeInt(label.getAddress());
                output.writeUTF(label.getName());
            }
            output.writeInt(cells.size());
            for (Map.Entry<Integer, Integer> cell : cells.entrySet()) {
                output.writeInt(cell.getKey());
                output.writeInt(cell.getValue());
            }
        }
    }

    /**
     * Reads a program image.
     *
     * @param file the file
     * @return the program
     * @throws IOException if the file cannot be read, or it is not a program image
     */
    public static RaspProgram load(Path file) throws IOException {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (input.readInt() != MAGIC) {
                throw new IOException("It is not a RASP program image");
            }
            int version = input.readInt();
            if (version != VERSION) {
                throw new IOException("Unsupported version of the RASP program image: " + version);
            }
            int entryPoint = input.readInt();
            List<Integer> inputs = new ArrayList<>();
            for (int i = readCount(input); i > 0; i--) {
                inputs.add(input.readInt());
            }
            List<RaspLabel> labels = new ArrayList<>();
            for (int i = readCount(input); i > 0; i--) {
                int address = input.readInt();
                labels.add(new RaspLabel(address, input.readUTF()));
            }
            Map<Integer, Integer> cells = new TreeMap<>();
            for (int i = readCount(input); i > 0; i--) {
                int address = input.readInt();
                cells.put(address, input.readInt());
            }
            return new RaspProgram(cells, labels, inputs, entryPoint);
        } catch (EOFException e) {
            throw new IOException("The RASP program image is incomplete", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("The RASP program image is damaged: " + e.getMessage(), e);
        }
    }

    private static int readCount(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > RaspMemoryContext.SIZE) {
            throw new IOException("The RASP program image is damaged: wrong count " + count);
        }
        return count;
    }

    private static void checkAddress(int address) {
        if (address < 0 || address >= RaspMemoryContext.SIZE) {
            throw new IllegalArgumentException("Address " + address + " is out of the memory (0 - "
                    + (RaspMemoryContext.SIZE - 1) + ")");
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RaspProgram that = (RaspProgram) o;
        return entryPoint == that.entryPoint && cells.equals(that.cells) && labels.equals(that.labels)
                && inputs.equals(that.inputs);
    }

    @Override
    public int hashCode() {
        return Objects.hash(cells, labels, inputs, entryPoint);
    }
}
