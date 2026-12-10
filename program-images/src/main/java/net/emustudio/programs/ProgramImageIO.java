/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class ProgramImageIO {
    private static final String COMMON_FILTER = "maxdepth=16;maxrefs=2097152;maxarray=1048576;maxbytes=67108864;"
            + "java.lang.Object;java.lang.Integer;java.lang.Number;java.lang.String;"
            + "java.util.HashMap;java.util.LinkedHashMap;java.util.Map$Entry;java.util.ArrayList;"
            + "java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN;"
            + "java.util.ImmutableCollections$Map1;java.util.ImmutableCollections$MapN;";

    private ProgramImageIO() {
    }

    static ObjectInputFilter filter(String extraTypes) {
        return ObjectInputFilter.Config.createFilter(COMMON_FILTER + extraTypes + "!*");
    }

    static <T> T read(Path path, ObjectInputFilter filter, ImageReader<T> reader)
            throws IOException, ClassNotFoundException {
        try (var buffer = new BufferedInputStream(new FileInputStream(path.toFile()));
             var input = new ImageInputStream(buffer, filter)) {
            return reader.read(input);
        }
    }

    @FunctionalInterface
    interface ImageReader<T> {
        T read(ObjectInputStream input) throws IOException, ClassNotFoundException;
    }

    private static final class ImageInputStream extends ObjectInputStream {
        ImageInputStream(InputStream stream, ObjectInputFilter filter) throws IOException {
            super(stream);
            ObjectInputFilter configured = getObjectInputFilter();
            setObjectInputFilter(info -> configured != null
                    && configured.checkInput(info) == ObjectInputFilter.Status.REJECTED
                    ? ObjectInputFilter.Status.REJECTED : filter.checkInput(info));
        }
    }

    static <T> Map<Integer, T> readMap(ObjectInputStream input, Class<T> type)
            throws IOException, ClassNotFoundException {
        Map<Integer, T> items = new HashMap<>();
        for (var entry : ((Map<?, ?>) input.readObject()).entrySet()) {
            int address = (Integer) entry.getKey();
            items.put(address, Objects.requireNonNull(type.cast(entry.getValue())));
        }
        return items;
    }

    static <T> List<T> readList(ObjectInputStream input, Class<T> type) throws IOException, ClassNotFoundException {
        List<T> items = new ArrayList<>();
        for (Object value : (List<?>) input.readObject()) {
            items.add(Objects.requireNonNull(type.cast(value)));
        }
        return items;
    }

    static void write(Path path, Object... fields) throws IOException {
        try (var buffer = new BufferedOutputStream(new FileOutputStream(path.toFile()));
             var output = new ObjectOutputStream(buffer)) {
            for (Object field : fields) {
                output.writeObject(field);
            }
        }
    }
}
