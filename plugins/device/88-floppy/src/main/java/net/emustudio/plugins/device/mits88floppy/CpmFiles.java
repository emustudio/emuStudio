/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.entry.CpmFile;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * CP/M files on the image mounted in a drive.
 */
public final class CpmFiles {
    private final Drive drive;
    private final CpmFormat format;

    public CpmFiles(Drive drive, CpmFormat format) {
        this.drive = Objects.requireNonNull(drive);
        this.format = Objects.requireNonNull(format);
    }

    public List<Entry> list() throws IOException {
        return access(false, fileSystem -> fileSystem.listValidFiles()
                .map(file -> new Entry(file.status & 0xFF, file.getFileName()))
                .distinct()
                .sorted(Comparator.comparingInt(Entry::getUser).thenComparing(Entry::getName))
                .collect(Collectors.toList()));
    }

    /**
     * Copies host files to the disk, for the user 0.
     *
     * @param hostFiles files of the host; their names must be CP/M names
     * @throws IOException if a file exists on the disk, or the files do not fit; no file is copied then
     */
    public void upload(List<Path> hostFiles) throws IOException {
        Map<String, byte[]> contents = new LinkedHashMap<>();
        for (Path hostFile : hostFiles) {
            String name = hostFile.getFileName().toString().toUpperCase(Locale.ENGLISH);
            checkName(name);
            if (Files.size(hostFile) > format.imageSize()) {
                throw new IOException("The file is bigger than the disk: " + hostFile);
            }
            if (contents.put(name, Files.readAllBytes(hostFile)) != null) {
                throw new IOException("More files have the CP/M name " + name);
            }
        }
        access(true, fileSystem -> {
            for (Map.Entry<String, byte[]> file : contents.entrySet()) {
                fileSystem.writeUserZeroFile(file.getKey(), file.getValue());
            }
            return null;
        });
    }

    /**
     * Copies files from the disk to a directory of the host. Files of the user 0 are saved right there, files of other
     * users in the subdirectory {@code user-N}. An existing host file is not overwritten. If a file cannot be saved, the
     * others are saved anyway.
     *
     * @param entries   files on the disk
     * @param directory directory of the host
     * @return files which were not saved, with the reasons; empty if all were saved
     */
    public Map<Entry, Exception> download(List<Entry> entries, Path directory) {
        Map<Entry, Exception> failures = new LinkedHashMap<>();
        for (Entry entry : entries) {
            try {
                download(entry, directory);
            } catch (IOException | IllegalArgumentException e) {
                failures.put(entry, e);
            }
        }
        return failures;
    }

    private void download(Entry entry, Path directory) throws IOException {
        // the name comes from the disk, and must not lead out of the directory
        checkName(entry.name);
        if (entry.name.contains("/") || entry.name.contains("\\")) {
            throw new IOException("The host cannot have a file with this name");
        }
        byte[] content = access(false, fileSystem -> fileSystem.readFileBytes(entry.user, entry.name));
        Path target = directory;
        if (entry.user != 0) {
            target = Files.createDirectories(directory.resolve("user-" + entry.user));
        }
        Files.write(target.resolve(entry.name), content, CREATE_NEW, WRITE);
    }

    /**
     * Deletes files from the disk.
     *
     * @param entries files on the disk
     * @throws IOException if a file cannot be deleted; no file is deleted then
     */
    public void delete(List<Entry> entries) throws IOException {
        access(true, fileSystem -> {
            for (Entry entry : entries) {
                fileSystem.removeFile(entry.user, entry.name);
            }
            return null;
        });
    }

    private static void checkName(String name) throws IOException {
        try {
            CpmFile.checkFileName(name);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private <T> T access(boolean write, Operation<T> operation) throws IOException {
        return drive.accessCpm(format, write, driveIO -> {
            CpmFileSystem fileSystem = new CpmFileSystem(driveIO);
            fileSystem.validateDirectory();
            return operation.run(fileSystem);
        });
    }

    private interface Operation<T> {
        T run(CpmFileSystem fileSystem) throws IOException;
    }

    public static final class Entry {
        private final int user;
        private final String name;

        public Entry(int user, String name) {
            this.user = user;
            this.name = Objects.requireNonNull(name);
        }

        public int getUser() {
            return user;
        }

        public String getName() {
            return name;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Entry && ((Entry) o).user == user && ((Entry) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(user, name);
        }

        @Override
        public String toString() {
            return user + ": " + name;
        }
    }
}
