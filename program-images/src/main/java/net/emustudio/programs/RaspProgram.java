/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;


import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An immutable RASP program and the layout of its .brasp image. */
public final class RaspProgram {
    private static final ObjectInputFilter IMAGE_FILTER = ProgramImageIO.filter("");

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
        try {
            return ProgramImageIO.read(path, IMAGE_FILTER, input -> {
                int programLocation = (Integer) input.readObject();
                var labels = ProgramImageIO.readMap(input, String.class);
                var inputs = ProgramImageIO.readList(input, Integer.class);
                var cells = ProgramImageIO.readMap(input, Integer.class);
                return new RaspProgram(cells, labels, inputs, programLocation);
            });
        } catch (ClassCastException | NullPointerException malformedImage) {
            var failure = new InvalidObjectException("Invalid RASP memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }
    }

    public void write(Path path) throws IOException {
        ProgramImageIO.write(path, programLocation, new HashMap<>(labels), new ArrayList<>(inputs), new HashMap<>(cells));
    }
}
