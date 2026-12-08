/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.ReadWriteLockSupport;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamValue;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class MemoryContextImpl extends AbstractMemoryContext<RamInstruction> implements RamMemoryContext {
    private static final ObjectInputFilter IMAGE_FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=16;maxrefs=2097152;maxarray=1048576;maxbytes=67108864;"
                    + "java.lang.Object;java.lang.Integer;java.lang.Number;java.lang.String;java.lang.Enum;"
                    + "java.util.HashMap;java.util.LinkedHashMap;java.util.Map$Entry;java.util.ArrayList;"
                    + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
                    + "java.util.ImmutableCollections$Map1;java.util.ImmutableCollections$MapN;"
                    + "net.emustudio.plugins.compiler.ram.ast.Instruction;net.emustudio.plugins.compiler.ram.ast.Label;"
                    + "net.emustudio.plugins.compiler.ram.ast.Value;"
                    + RamInstruction.Opcode.class.getName() + ";" + RamInstruction.Direction.class.getName() + ";"
                    + RamValue.Type.class.getName() + ";!*"
    );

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

    public void deserialize(String filename) throws IOException, ClassNotFoundException {
        Map<Integer, RamLabel> imageLabels = new HashMap<>();
        List<RamValue> imageInputs = new ArrayList<>();
        Map<Integer, RamInstruction> imageMemory = new HashMap<>();
        try (InputStream file = new FileInputStream(filename);
             InputStream buffer = new BufferedInputStream(file);
             ImageInputStream input = new ImageInputStream(buffer)) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) input.readObject()).entrySet()) {
                int address = (Integer) entry.getKey();
                String label = Objects.requireNonNull((String) entry.getValue());
                imageLabels.put(address, new RamLabel() {
                    @Override
                    public int getAddress() {
                        return address;
                    }

                    @Override
                    public String getLabel() {
                        return label;
                    }
                });
            }
            for (Object value : (List<?>) input.readObject()) {
                imageInputs.add(Objects.requireNonNull((RamValue) value));
            }
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) input.readObject()).entrySet()) {
                int address = (Integer) entry.getKey();
                imageMemory.put(address, Objects.requireNonNull((RamInstruction) entry.getValue()));
            }
        } catch (ClassCastException | NullPointerException malformedImage) {
            InvalidObjectException failure = new InvalidObjectException("Invalid RAM memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }

        rwl.lockWrite(() -> {
            labels.clear();
            labels.putAll(imageLabels);
            inputs.clear();
            inputs.addAll(imageInputs);
            memory.clear();
            memory.putAll(imageMemory);
        });
        notifyMemoryContentChanged(-1);
        notifyMemorySizeChanged();
    }

    private static final class ImageInputStream extends ObjectInputStream {
        private ImageInputStream(InputStream stream) throws IOException {
            super(stream);
            ObjectInputFilter configuredFilter = getObjectInputFilter();
            setObjectInputFilter(info -> configuredFilter != null
                    && configuredFilter.checkInput(info) == ObjectInputFilter.Status.REJECTED
                    ? ObjectInputFilter.Status.REJECTED : IMAGE_FILTER.checkInput(info));
        }
    }

    public void destroy() {
        clear();
    }

    @Override
    public List<RamValue> getInputs() {
        return rwl.lockRead(() -> List.copyOf(inputs));
    }
}
