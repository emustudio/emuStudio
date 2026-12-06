/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Snapshot of the installed plugin library and the artifacts referenced by a computer. */
public final class PluginCatalog {
    private final Map<Path, Entry> entries;
    private final List<Entry> library;

    private PluginCatalog(Map<Path, Entry> entries, List<Entry> library) {
        this.entries = Map.copyOf(entries);
        this.library = List.copyOf(library);
    }

    public static PluginCatalog load(Map<Path, PLUGIN_TYPE> referenced) {
        Map<Path, Entry> entries = new HashMap<>();
        List<Entry> library = new ArrayList<>();
        for (PLUGIN_TYPE type : PLUGIN_TYPE.values()) {
            for (String filename : installedFiles(type)) {
                Path path = ConfigFiles.getAbsolutePluginPath(filename, type).toAbsolutePath().normalize();
                Entry entry = inspect(path, type);
                entries.put(path, entry);
                if (entry.descriptor().isPresent()) {
                    library.add(entry);
                }
            }
        }
        referenced.forEach((path, type) -> {
            Path normalized = path.toAbsolutePath().normalize();
            entries.computeIfAbsent(normalized, key -> inspect(key, type));
        });
        library.sort(Comparator.comparing(Entry::type)
                .thenComparing(entry -> entry.descriptor().orElseThrow().category())
                .thenComparing(Entry::title, String.CASE_INSENSITIVE_ORDER));
        return new PluginCatalog(entries, library);
    }

    public List<Entry> library() {
        return library;
    }

    public Entry entry(Path path, PLUGIN_TYPE type) {
        Entry entry = entries.get(path.toAbsolutePath().normalize());
        if (entry == null) {
            return new Entry(path, type, null, "JAR was not found in the plugin library");
        }
        return entry.forExpectedType(path, type, "the computer config uses it as");
    }

    public static String typeLabel(PLUGIN_TYPE type) {
        String name = type.name();
        return type == PLUGIN_TYPE.CPU ? name : name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    private static List<String> installedFiles(PLUGIN_TYPE type) {
        try {
            return ConfigFiles.listPluginFiles(type);
        } catch (IOException missingDirectory) {
            return List.of();
        }
    }

    private static Entry inspect(Path path, PLUGIN_TYPE type) {
        try {
            var file = path.toFile();
            var result = new PluginLoader().loadPlugins(List.of(file));
            try (var loader = result.getClassLoader()) {
                var descriptor = result.getPlugins().get(file).descriptor;
                return new Entry(path, descriptor.type(), descriptor, "")
                        .forExpectedType(path, type, "the selected slot uses");
            }
        } catch (java.io.FileNotFoundException | NoSuchFileException missingFile) {
            return new Entry(path, type, null, "JAR file is missing");
        } catch (IOException | InvalidPluginException | SecurityException invalid) {
            return new Entry(path, type, null, invalid.getMessage());
        }
    }

    public static final class Entry {
        private final Path path;
        private final PLUGIN_TYPE type;
        private final PluginDescriptor descriptor;
        private final String problem;

        private Entry(Path path, PLUGIN_TYPE type, PluginDescriptor descriptor, String problem) {
            this.path = path;
            this.type = type;
            this.descriptor = descriptor;
            this.problem = problem;
        }

        private Entry forExpectedType(Path requestedPath, PLUGIN_TYPE expected, String usage) {
            if (descriptor == null || type == expected) {
                return this;
            }
            return new Entry(requestedPath, expected, null,
                    "Plugin declares " + typeLabel(type) + " and " + usage + " " + typeLabel(expected));
        }

        public String filename() {
            return path.getFileName().toString();
        }

        public PLUGIN_TYPE type() {
            return type;
        }

        public Optional<PluginDescriptor> descriptor() {
            return Optional.ofNullable(descriptor);
        }

        public String problem() {
            return problem;
        }

        public String title() {
            return descriptor == null ? "Plugin unavailable" : descriptor.title();
        }
    }
}
