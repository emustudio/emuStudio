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
package net.emustudio.plugins.memory.ram;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ThreadSafe
public class MemoryContextImpl extends AbstractMemoryContext<RamInstruction> implements RamMemoryContext {
    @GuardedBy("this")
    private final RamInstruction[] cells = new RamInstruction[SIZE];
    @GuardedBy("this")
    private final Map<Integer, RamLabel> labels = new HashMap<>();
    @GuardedBy("this")
    private List<RamValue> inputs = List.of();
    @GuardedBy("this")
    private int used;

    @Override
    public RamInstruction read(int address) {
        return peek(address);
    }

    @Override
    public RamInstruction[] read(int address, int count) {
        checkRange(address, count);
        synchronized (this) {
            return Arrays.copyOfRange(cells, address, address + count);
        }
    }

    @Override
    public void write(int address, RamInstruction value) {
        write(address, new RamInstruction[]{value});
    }

    @Override
    public void write(int address, RamInstruction[] values) {
        checkRange(address, values.length);
        if (values.length == 0) {
            return;
        }
        synchronized (this) {
            System.arraycopy(values, 0, cells, address, values.length);
            updateUsed(address + values.length);
        }
        notifyMemoryChanged(address, address + values.length - 1);
    }

    @Override
    public RamInstruction peek(int address) {
        checkRange(address, 1);
        synchronized (this) {
            return cells[address];
        }
    }

    @Override
    public synchronized List<RamValue> getInputs() {
        return inputs;
    }

    @Override
    public synchronized Optional<RamLabel> getLabel(int address) {
        return Optional.ofNullable(labels.get(address));
    }

    /**
     * Returns the number of cells up to the last instruction.
     *
     * @return address of the last instruction plus one; 0 if the memory is empty
     */
    public synchronized int getUsedSize() {
        return used;
    }

    /**
     * Replaces the content of the memory with a program.
     *
     * @param program the program
     * @throws IOException if the program does not fit in the memory
     */
    public void load(RamProgram program) throws IOException {
        List<RamInstruction> instructions = program.getInstructions();
        if (instructions.size() > SIZE) {
            throw new IOException("The program has " + instructions.size() + " instructions, but the memory has only "
                    + SIZE + " cells");
        }
        int changed;
        synchronized (this) {
            changed = Math.max(used, instructions.size());
            Arrays.fill(cells, null);
            for (int address = 0; address < instructions.size(); address++) {
                cells[address] = instructions.get(address);
            }
            labels.clear();
            for (RamLabel label : program.getLabels()) {
                labels.put(label.getAddress(), label);
            }
            inputs = program.getInputs();
            used = instructions.size();
        }
        if (changed > 0) {
            notifyMemoryChanged(0, changed - 1);
        }
    }

    /**
     * Returns the content of the memory as a program.
     *
     * @return the program
     * @throws IOException if there is an empty cell before the last instruction
     */
    public RamProgram toProgram() throws IOException {
        List<RamInstruction> instructions = new ArrayList<>();
        synchronized (this) {
            for (int address = 0; address < used; address++) {
                if (cells[address] == null) {
                    throw new IOException("The memory has an empty cell at address " + address);
                }
                instructions.add(cells[address]);
            }
            return new RamProgram(instructions, new ArrayList<>(labels.values()), inputs);
        }
    }

    /**
     * Saves the memory as text, one instruction per line.
     *
     * @param file the file
     * @throws IOException if the file cannot be written
     */
    public void dumpText(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        synchronized (this) {
            for (int address = 0; address < used; address++) {
                RamLabel label = labels.get(address);
                lines.add(String.format("%05d  %-15s %s", address, (label == null) ? "" : label.getName() + ":",
                        (cells[address] == null) ? "" : cells[address]).stripTrailing());
            }
        }
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        }
    }

    /**
     * Empties all cells, and forgets the labels and the input.
     */
    public void clear() {
        int changed;
        synchronized (this) {
            changed = used;
            Arrays.fill(cells, null);
            labels.clear();
            inputs = List.of();
            used = 0;
        }
        if (changed > 0) {
            notifyMemoryChanged(0, changed - 1);
        }
    }

    @GuardedBy("this")
    private void updateUsed(int end) {
        if (end > used) {
            used = end;
        }
        while (used > 0 && cells[used - 1] == null) {
            used--;
        }
    }

    private static void checkRange(int address, int count) {
        if (address < 0 || count < 0 || address > SIZE - count) {
            throw new IndexOutOfBoundsException("Addresses " + address + ".." + (address + count - 1)
                    + " are out of the memory (0 - " + (SIZE - 1) + ")");
        }
    }
}
