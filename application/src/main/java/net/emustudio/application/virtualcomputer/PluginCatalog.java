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
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.plugin.PluginDescriptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plugins in a plugin directory, known only from their descriptors. No plugin class is loaded.
 */
public class PluginCatalog {

    /**
     * Lists plugin JARs of a type.
     *
     * @param directory directory with plugins of the type
     * @param type      plugin type
     * @return valid plugins sorted by title, then broken ones sorted by file name; empty if the directory does not exist
     * @throws IOException if the directory cannot be read
     */
    public static List<Entry> list(Path directory, PluginDescriptor.Type type) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files
                    .filter(file -> Files.isRegularFile(file) && file.getFileName().toString().endsWith(".jar"))
                    .map(file -> read(file, type))
                    .sorted(Comparator
                            .comparing(Entry::isBroken)
                            .thenComparing(entry -> entry.getTitle().toLowerCase(Locale.ROOT))
                            .thenComparing(Entry::getFileName))
                    .collect(Collectors.toList());
        }
    }

    static Entry read(Path jar, PluginDescriptor.Type type) {
        String fileName = jar.getFileName().toString();
        try {
            PluginDescriptor descriptor = PluginLoader.readDescriptor(jar);
            if (descriptor.getType() != type) {
                return Entry.broken(fileName, "Plugin " + jar + " is of type " + descriptor.getType() + ", not " + type);
            }
            return new Entry(fileName, descriptor, null);
        } catch (InvalidPluginException e) {
            return Entry.broken(fileName, e.getMessage());
        }
    }

    public static final class Entry {
        private final String fileName;
        private final PluginDescriptor descriptor;
        private final String error;

        private Entry(String fileName, PluginDescriptor descriptor, String error) {
            this.fileName = Objects.requireNonNull(fileName);
            this.descriptor = descriptor;
            this.error = error;
        }

        static Entry broken(String fileName, String error) {
            return new Entry(fileName, null, Objects.requireNonNull(error));
        }

        /**
         * @return file name, relative to the plugin directory
         */
        public String getFileName() {
            return fileName;
        }

        public Optional<PluginDescriptor> getDescriptor() {
            return Optional.ofNullable(descriptor);
        }

        /**
         * @return why the plugin cannot be used; it names the file, the descriptor key and the reason
         */
        public Optional<String> getError() {
            return Optional.ofNullable(error);
        }

        public boolean isBroken() {
            return descriptor == null;
        }

        /**
         * @return title of the plugin, or the file name of a broken plugin
         */
        public String getTitle() {
            return descriptor != null ? descriptor.getTitle() : fileName;
        }

        @Override
        public String toString() {
            return getTitle();
        }
    }
}
