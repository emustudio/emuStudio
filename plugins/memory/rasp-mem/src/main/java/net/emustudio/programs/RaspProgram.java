/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** An immutable RASP program and the layout of its .brasp image. */
public final class RaspProgram {
    private static final ObjectInputFilter IMAGE_FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=16;maxrefs=2097152;maxarray=1048576;maxbytes=67108864;"
                    + "java.lang.Object;java.lang.Integer;java.lang.Number;java.lang.String;"
                    + "java.util.HashMap;java.util.LinkedHashMap;java.util.Map$Entry;java.util.ArrayList;"
                    + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
                    + "java.util.ImmutableCollections$Map1;java.util.ImmutableCollections$MapN;!*");

    public final Map<Integer, Integer> cells;
    public final Map<Integer, String> labels;
    public final List<Integer> inputs;
    public final int programLocation;

    public RaspProgram(Map<Integer, Integer> cells, Map<Integer, String> labels, List<Integer> inputs,
                       int programLocation) {
        this.cells = Map.copyOf(cells);
        this.labels = Map.copyOf(labels);
        this.inputs = List.copyOf(inputs);
        this.programLocation = programLocation;
    }

    public static RaspProgram read(Path path) throws IOException, ClassNotFoundException {
        try (var buffer = new BufferedInputStream(new FileInputStream(path.toFile()));
             var input = new ObjectInputStream(buffer)) {
            ObjectInputFilter configured = input.getObjectInputFilter();
            input.setObjectInputFilter(info -> configured != null
                    && configured.checkInput(info) == ObjectInputFilter.Status.REJECTED
                    ? ObjectInputFilter.Status.REJECTED : IMAGE_FILTER.checkInput(info));
            int programLocation = (Integer) input.readObject();
            var labels = readMap(input, String.class);
            List<Integer> inputs = new ArrayList<>();
            for (Object value : (List<?>) input.readObject()) {
                inputs.add(Objects.requireNonNull((Integer) value));
            }
            return new RaspProgram(readMap(input, Integer.class), labels, inputs, programLocation);
        } catch (ClassCastException | NullPointerException malformedImage) {
            var failure = new InvalidObjectException("Invalid RASP memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }
    }

    public void write(Path path) throws IOException {
        try (var buffer = new BufferedOutputStream(new FileOutputStream(path.toFile()));
             var output = new ObjectOutputStream(buffer)) {
            output.writeObject(programLocation);
            output.writeObject(new HashMap<>(labels));
            output.writeObject(new ArrayList<>(inputs));
            output.writeObject(new HashMap<>(cells));
        }
    }

    private static <T> Map<Integer, T> readMap(ObjectInputStream input, Class<T> type)
            throws IOException, ClassNotFoundException {
        Map<Integer, T> items = new HashMap<>();
        for (var entry : ((Map<?, ?>) input.readObject()).entrySet()) {
            int address = (Integer) entry.getKey();
            items.put(address, Objects.requireNonNull(type.cast(entry.getValue())));
        }
        return items;
    }
}
