/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.ReadWriteLockSupport;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamValue;

import net.emustudio.programs.RamProgram;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class MemoryContextImpl extends AbstractMemoryContext<RamInstruction> implements RamMemoryContext {
    @Override
    public String getName() {
        return "RAM program memory";
    }

    private final Map<Integer, RamInstruction> memory = new HashMap<>();
    private final Map<Integer, RamLabel> labels = new HashMap<>();
    private final List<RamValue> inputs = new ArrayList<>();
    private final ReadWriteLockSupport rwl = new ReadWriteLockSupport();

    protected MemoryContextImpl() {
    }

    @Override
    public void clear() {
        rwl.lockWrite(() -> {
            memory.clear();
            labels.clear();
            inputs.clear();
        });
        notifyMemoryContentChanged(-1);
        notifyMemorySizeChanged();
    }

    @Override
    public int getSize() {
        return rwl.lockRead(memory::size);
    }

    @Override
    public RamInstruction read(int address) {
        return rwl.lockRead(() -> memory.get(address));
    }

    @Override
    public RamInstruction[] read(int address, int count) {
        List<RamInstruction> copy = new ArrayList<>();
        rwl.lockRead(() -> {
            for (int i = address; i < address + count; i++) {
                copy.add(memory.get(i));
            }
        });
        return copy.toArray(new RamInstruction[0]);
    }

    @Override
    public void write(int address, RamInstruction value) {
        AtomicBoolean sizeChanged = new AtomicBoolean();
        rwl.lockWrite(() -> {
            sizeChanged.set(!memory.containsKey(address));
            memory.put(address, value);
        });
        if (sizeChanged.get()) {
            notifyMemorySizeChanged();
        }
        notifyMemoryContentChanged(address);
    }

    @Override
    public void write(int address, RamInstruction[] values, int count) {
        AtomicBoolean sizeChanged = new AtomicBoolean();
        rwl.lockWrite(() -> {
            for (int i = 0; i < count; i++) {
                sizeChanged.set(sizeChanged.get() || !memory.containsKey(address + i));
                memory.put(address + i, values[i]);
            }
        });
        if (sizeChanged.get()) {
            notifyMemorySizeChanged();
        }
        for (int i = 0; i < count; i++) {
            notifyMemoryContentChanged(address + i);
        }
    }

    @Override
    public void setLabels(List<RamLabel> labels) {
        rwl.lockWrite(() -> {
            this.labels.clear();
            for (RamLabel label : labels) {
                this.labels.put(label.getAddress(), label);
            }
        });
    }

    @Override
    public Optional<RamLabel> getLabel(int address) {
        return rwl.lockRead(() -> Optional.ofNullable(labels.get(address)));
    }

    @Override
    public void setInputs(List<RamValue> inputs) {
        rwl.lockWrite(() -> {
            this.inputs.clear();
            this.inputs.addAll(inputs);
        });
    }

    void replaceProgram(RamProgram program) {
        rwl.lockWrite(() -> {
            labels.clear();
            program.labels.forEach((address, name) -> labels.put(address, new RamLabel() {
                @Override
                public int getAddress() {
                    return address;
                }

                @Override
                public String getLabel() {
                    return name;
                }
            }));
            inputs.clear();
            inputs.addAll(program.inputs);
            memory.clear();
            memory.putAll(program.cells);
        });
        notifyMemoryContentChanged(-1);
        notifyMemorySizeChanged();
    }

    public void deserialize(String filename) throws IOException, ClassNotFoundException {
        replaceProgram(RamProgram.read(Path.of(filename)));
    }

    public void destroy() {
        clear();
    }

    @Override
    public List<RamValue> getInputs() {
        return rwl.lockRead(() -> List.copyOf(inputs));
    }
}
