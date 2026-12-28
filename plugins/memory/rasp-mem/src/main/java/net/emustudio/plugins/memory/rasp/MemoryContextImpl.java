/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2016-2017  Michal Šipoš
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
package net.emustudio.plugins.memory.rasp;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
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
import java.util.TreeMap;

@ThreadSafe
public class MemoryContextImpl extends AbstractMemoryContext<Integer> implements RaspMemoryContext {
    @GuardedBy("this")
    private final int[] cells = new int[SIZE];
    @GuardedBy("this")
    private final Map<Integer, RaspLabel> labels = new HashMap<>();
    @GuardedBy("this")
    private List<Integer> inputs = List.of();
    @GuardedBy("this")
    private int entryPoint;
    @GuardedBy("this")
    private int used;

    @Override
    public Integer read(int address) {
        return peek(address);
    }

    @Override
    public Integer[] read(int address, int count) {
        checkRange(address, count);
        Integer[] result = new Integer[count];
        synchronized (this) {
            for (int i = 0; i < count; i++) {
                result[i] = cells[address + i];
            }
        }
        return result;
    }

    @Override
    public void write(int address, Integer value) {
        write(address, new Integer[]{value});
    }

    @Override
    public void write(int address, Integer[] values) {
        checkRange(address, values.length);
        if (values.length == 0) {
            return;
        }
        synchronized (this) {
            for (int i = 0; i < values.length; i++) {
                cells[address + i] = values[i];
            }
            used = Math.max(used, address + values.length);
        }
        notifyMemoryChanged(address, address + values.length - 1);
    }

    @Override
    public Integer peek(int address) {
        checkRange(address, 1);
        synchronized (this) {
            return cells[address];
        }
    }

    @Override
    public synchronized List<Integer> getInputs() {
        return inputs;
    }

    @Override
    public synchronized Optional<RaspLabel> getLabel(int address) {
        return Optional.ofNullable(labels.get(address));
    }

    /**
     * Returns the address of the first instruction of the loaded program.
     *
     * @return the address; 0 if no program was loaded
     */
    public synchronized int getEntryPoint() {
        return entryPoint;
    }

    /**
     * Returns the number of cells up to the last one which a program or the CPU has set.
     *
     * @return the number of cells which are worth showing
     */
    public synchronized int getUsedSize() {
        return used;
    }

    /**
     * Replaces the content of the memory with a program.
     *
     * @param program the program
     */
    public void load(RaspProgram program) {
        int changed;
        synchronized (this) {
            changed = used;
            Arrays.fill(cells, 0);
            labels.clear();
            used = 0;
            for (Map.Entry<Integer, Integer> cell : program.getCells().entrySet()) {
                cells[cell.getKey()] = cell.getValue();
                used = Math.max(used, cell.getKey() + 1);
            }
            for (RaspLabel label : program.getLabels()) {
                labels.put(label.getAddress(), label);
                used = Math.min(SIZE, Math.max(used, label.getAddress() + 1));
            }
            inputs = program.getInputs();
            entryPoint = program.getEntryPoint();
            changed = Math.max(changed, used);
        }
        if (changed > 0) {
            notifyMemoryChanged(0, changed - 1);
        }
    }

    /**
     * Returns the content of the memory as a program, with the entry point of the loaded program.
     *
     * @return the program
     */
    public synchronized RaspProgram toProgram() {
        Map<Integer, Integer> content = new TreeMap<>();
        for (int address = 0; address < used; address++) {
            if (cells[address] != 0) {
                content.put(address, cells[address]);
            }
        }
        return new RaspProgram(content, new ArrayList<>(labels.values()), inputs, entryPoint);
    }

    /**
     * Returns the cells which are worth showing, with the entry point of the loaded program.
     *
     * @return the snapshot
     */
    public synchronized Disassembly disassemble() {
        return new Disassembly(Arrays.copyOf(cells, used), entryPoint);
    }

    /**
     * Saves the memory as text, one cell per line.
     *
     * @param file the file
     * @throws IOException if the file cannot be written
     */
    public void dumpText(Path file) throws IOException {
        Disassembly disassembly = disassemble();
        List<String> lines = new ArrayList<>();
        for (int address = 0; address < disassembly.size(); address++) {
            String label = getLabel(address).map(l -> l.getName() + ":").orElse("");
            lines.add(String.format("%05d  %-15s %11d  %s", address, label, disassembly.getValue(address),
                    disassembly.getInstruction(address).orElse("")).stripTrailing());
        }
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
        }
    }

    /**
     * Sets all cells to 0, and forgets the labels and the input.
     */
    public void clear() {
        int changed;
        synchronized (this) {
            changed = used;
            Arrays.fill(cells, 0);
            labels.clear();
            inputs = List.of();
            entryPoint = 0;
            used = 0;
        }
        if (changed > 0) {
            notifyMemoryChanged(0, changed - 1);
        }
    }

    private static void checkRange(int address, int count) {
        if (address < 0 || count < 0 || address > SIZE - count) {
            throw new IndexOutOfBoundsException("Addresses " + address + ".." + (address + count - 1)
                    + " are out of the memory (0 - " + (SIZE - 1) + ")");
        }
    }
}
