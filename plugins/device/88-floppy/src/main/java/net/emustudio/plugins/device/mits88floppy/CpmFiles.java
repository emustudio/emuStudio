/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.entry.CpmFile;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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
     * Copies a host file to the disk, for the user 0.
     *
     * @param hostFile file of the host; its name must be a CP/M name
     * @throws IOException if the file exists on the disk, or it does not fit
     */
    public void upload(Path hostFile) throws IOException {
        String name = hostFile.getFileName().toString().toUpperCase(Locale.ENGLISH);
        try {
            CpmFile.checkFileName(name);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        if (Files.size(hostFile) > format.imageSize()) {
            throw new IOException("The file is bigger than the disk: " + hostFile);
        }
        byte[] content = Files.readAllBytes(hostFile);
        access(true, fileSystem -> {
            fileSystem.writeUserZeroFile(name, content);
            return null;
        });
    }

    /**
     * Copies a file from the disk to the host.
     *
     * @param entry    file on the disk
     * @param hostFile new file of the host
     * @throws IOException if the host file exists or cannot be written
     */
    public void download(Entry entry, Path hostFile) throws IOException {
        byte[] content = access(false, fileSystem -> fileSystem.readFileBytes(entry.user, entry.name));
        try {
            Files.write(hostFile, content, CREATE_NEW, WRITE);
        } catch (FileAlreadyExistsException e) {
            throw new IOException("The file already exists: " + hostFile, e);
        }
    }

    public void delete(Entry entry) throws IOException {
        access(true, fileSystem -> {
            fileSystem.removeFile(entry.user, entry.name);
            return null;
        });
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
