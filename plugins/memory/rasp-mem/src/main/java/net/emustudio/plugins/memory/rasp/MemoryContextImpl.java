/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.ReadWriteLockSupport;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class MemoryContextImpl extends AbstractMemoryContext<Integer> implements RaspMemoryContext {
    private static final ObjectInputFilter IMAGE_FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=16;maxrefs=2097152;maxarray=1048576;maxbytes=67108864;"
                    + "java.lang.Object;java.lang.Integer;java.lang.Number;java.lang.String;"
                    + "java.util.HashMap;java.util.LinkedHashMap;java.util.Map$Entry;java.util.ArrayList;"
                    + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
                    + "java.util.ImmutableCollections$Map1;java.util.ImmutableCollections$MapN;!*"
    );

    @Override
    public String getName() {
        return "RASP program memory";
    }

    private final Map<Integer, Integer> memory = new HashMap<>();
    private final Map<Integer, RaspLabel> labels = new HashMap<>();
    private final List<Integer> inputs = new ArrayList<>();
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
        return rwl.lockRead(() -> memory.keySet().stream().max(Comparator.naturalOrder()).orElse(0));
    }

    @Override
    public Integer read(int address) {
        return rwl.lockRead(() -> memory.getOrDefault(address, 0));
    }

    @Override
    public Integer[] read(int address, int count) {
        List<Integer> copy = new ArrayList<>();
        rwl.lockRead(() -> {
            for (int i = address; i < address + count; i++) {
                copy.add(memory.getOrDefault(i, 0));
            }
        });
        return copy.toArray(new Integer[0]);
    }

    @Override
    public void write(int address, Integer value) {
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
    public void write(int address, Integer[] values, int count) {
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
    public void setLabels(List<RaspLabel> labels) {
        rwl.lockWrite(() -> {
            this.labels.clear();
            for (RaspLabel label : labels) {
                this.labels.put(label.getAddress(), label);
            }
        });
    }

    @Override
    public Optional<RaspLabel> getLabel(int address) {
        return rwl.lockRead(() -> Optional.ofNullable(labels.get(address)));
    }

    @Override
    public void setInputs(List<Integer> inputs) {
        rwl.lockWrite(() -> {
            this.inputs.clear();
            this.inputs.addAll(inputs);
        });
    }

    @Override
    public List<Integer> getInputs() {
        return rwl.lockRead(() -> List.copyOf(inputs));
    }

    public void deserialize(String filename, Consumer<Integer> setProgramLocation) throws IOException, ClassNotFoundException {
        int programLocation;
        Map<Integer, RaspLabel> imageLabels = new HashMap<>();
        List<Integer> imageInputs = new ArrayList<>();
        Map<Integer, Integer> imageMemory = new HashMap<>();
        try (InputStream file = new FileInputStream(filename);
             InputStream buffer = new BufferedInputStream(file);
             ImageInputStream input = new ImageInputStream(buffer)) {
            programLocation = (Integer) input.readObject();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) input.readObject()).entrySet()) {
                int address = (Integer) entry.getKey();
                String label = Objects.requireNonNull((String) entry.getValue());
                imageLabels.put(address, new RaspLabel() {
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
                imageInputs.add(Objects.requireNonNull((Integer) value));
            }
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) input.readObject()).entrySet()) {
                int address = (Integer) entry.getKey();
                imageMemory.put(address, Objects.requireNonNull((Integer) entry.getValue()));
            }
        } catch (ClassCastException | NullPointerException malformedImage) {
            InvalidObjectException failure = new InvalidObjectException("Invalid RASP memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }

        rwl.lockWrite(() -> {
            setProgramLocation.accept(programLocation);
            labels.clear();
            labels.putAll(imageLabels);
            inputs.clear();
            inputs.addAll(imageInputs);
            memory.clear();
            memory.putAll(imageMemory);
        });
        notifyMemorySizeChanged();
        notifyMemoryContentChanged(-1);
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
}
