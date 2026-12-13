/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;

import net.emustudio.plugins.compiler.ram.ast.Instruction;
import net.emustudio.plugins.compiler.ram.ast.Label;
import net.emustudio.plugins.compiler.ram.ast.Value;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamValue;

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

/** An immutable RAM program and the layout of its .bram image. */
public final class RamProgram {
    private static final ObjectInputFilter IMAGE_FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=16;maxrefs=2097152;maxarray=1048576;maxbytes=67108864;"
                    + "java.lang.Object;java.lang.Integer;java.lang.Number;java.lang.String;"
                    + "java.util.HashMap;java.util.LinkedHashMap;java.util.Map$Entry;java.util.ArrayList;"
                    + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
                    + "java.util.ImmutableCollections$Map1;java.util.ImmutableCollections$MapN;"
                    + "java.lang.Enum;" + Instruction.class.getName() + ";" + Label.class.getName() + ";"
                    + Value.class.getName() + ";" + RamInstruction.Opcode.class.getName() + ";"
                    + RamInstruction.Direction.class.getName() + ";" + RamValue.Type.class.getName() + ";!*");

    public final Map<Integer, Instruction> cells;
    public final Map<Integer, String> labels;
    public final List<Value> inputs;

    public RamProgram(Map<Integer, Instruction> cells, Map<Integer, String> labels, List<Value> inputs) {
        this.cells = Map.copyOf(cells);
        this.labels = Map.copyOf(labels);
        this.inputs = List.copyOf(inputs);
    }

    public static RamProgram read(Path path) throws IOException, ClassNotFoundException {
        try (var buffer = new BufferedInputStream(new FileInputStream(path.toFile()));
             var input = new ObjectInputStream(buffer)) {
            ObjectInputFilter configured = input.getObjectInputFilter();
            input.setObjectInputFilter(info -> configured != null
                    && configured.checkInput(info) == ObjectInputFilter.Status.REJECTED
                    ? ObjectInputFilter.Status.REJECTED : IMAGE_FILTER.checkInput(info));
            var labels = readMap(input, String.class);
            List<Value> inputs = new ArrayList<>();
            for (Object value : (List<?>) input.readObject()) {
                inputs.add(Objects.requireNonNull((Value) value));
            }
            return new RamProgram(readMap(input, Instruction.class), labels, inputs);
        } catch (ClassCastException | NullPointerException malformedImage) {
            var failure = new InvalidObjectException("Invalid RAM memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }
    }

    public void write(Path path) throws IOException {
        try (var buffer = new BufferedOutputStream(new FileOutputStream(path.toFile()));
             var output = new ObjectOutputStream(buffer)) {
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
