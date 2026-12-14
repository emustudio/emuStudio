/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.plugins.device.cpmfs.CpmFileSystem;
import net.emustudio.plugins.device.cpmfs.CpmFormat;
import net.emustudio.plugins.device.cpmfs.DriveIO;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

final class HdskCpmFiles {
    private static final String NAME = "[A-Z0-9!#$%&'()@^_`{}~+\\-]";
    private static final Pattern CPM_NAME = Pattern.compile(NAME + "{1,8}(\\." + NAME + "{1,3})?");
    private final HdskController simh;
    private final MhdskController mits;
    private final MachineControl machine;

    HdskCpmFiles(HdskController simh, MhdskController mits, MachineControl machine) {
        this.simh = simh;
        this.mits = mits;
        this.machine = machine;
    }

    CpmFormat format() {
        return mits != null ? HdskCpmFormat.MITS : HdskCpmFormat.SIMH;
    }

    Image mounted(int drive) {
        return mits != null ? mits.cpmImage(drive) : simh.cpmImage(drive);
    }

    List<Entry> list(Image image) throws IOException {
        return access(image, false, fs -> fs.listValidFiles()
                .map(file -> new Entry(file.status & 0xFF, file.getFileName()))
                .distinct()
                .sorted(Comparator.comparingInt((Entry entry) -> entry.user).thenComparing(entry -> entry.name))
                .collect(Collectors.toList()));
    }

    CompletableFuture<Void> upload(Image image, List<Path> paths) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return readUploads(image, paths);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }).thenCompose(uploads -> mutate(image, fs -> {
            for (Transfer file : uploads) fs.writeUserZeroFile(file.entry.name, file.data);
            return null;
        }));
    }

    private List<Transfer> readUploads(Image image, List<Path> paths) throws IOException {
        int remaining = Math.toIntExact(image.format.imageSize());
        List<Transfer> uploads = new ArrayList<>();
        for (Path path : paths) {
            String name = checkedName(path.getFileName().toString());
            try (var source = Files.newInputStream(path)) {
                byte[] data = source.readNBytes(remaining + 1);
                if (data.length > remaining) throw new IOException("Selected files exceed the image capacity");
                remaining -= data.length;
                uploads.add(new Transfer(new Entry(0, name), data));
            }
        }
        return uploads;
    }

    void download(Image image, List<Entry> entries, Path directory) throws IOException {
        List<Transfer> files = access(image, false, fs -> {
            List<Transfer> result = new ArrayList<>();
            for (Entry entry : entries) result.add(new Transfer(entry, fs.readFileBytes(entry.user, entry.name)));
            return result;
        });
        List<Path> destinations = new ArrayList<>();
        for (Transfer file : files) {
            Path folder = file.entry.user == 0 ? directory : directory.resolve("user-" + file.entry.user);
            if (!folder.equals(directory)) {
                Files.createDirectories(folder);
                if (Files.isSymbolicLink(folder)) throw new IOException("Download folder is a symbolic link: " + folder);
            }
            Path destination = folder.resolve(checkedName(file.entry.name));
            if (Files.exists(destination)) throw new IOException("Host file already exists: " + destination);
            destinations.add(destination);
        }
        for (int i = 0; i < files.size(); i++) {
            try {
                Files.write(destinations.get(i), files.get(i).data, CREATE_NEW, WRITE);
            } catch (IOException failure) {
                throw new IOException("Downloaded " + i + " file(s). Could not write " + destinations.get(i)
                        + ": " + failure.getMessage(), failure);
            }
        }
    }

    CompletableFuture<Void> delete(Image image, List<Entry> entries) {
        return mutate(image, fs -> {
            for (Entry entry : entries) fs.removeFile(entry.user, entry.name);
            return null;
        });
    }

    private CompletableFuture<Void> mutate(Image image, Operation<Void> operation) {
        return machine.runWhilePaused(() -> {
            if (machine.isTimedRunning()) throw new IllegalStateException("Pause the CPU first");
            try {
                access(image, true, operation);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    private <T> T access(Image image, boolean write, Operation<T> operation) throws IOException {
        return mits != null ? mits.accessCpmImage(image, write, operation) : simh.accessCpmImage(image, write, operation);
    }

    private static String checkedName(String name) throws IOException {
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.equalsIgnoreCase(name) || !CPM_NAME.matcher(upper).matches()) {
            throw new IOException("Use a CP/M 8.3 file name: " + name);
        }
        return upper;
    }

    static String errorMessage(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof UncheckedIOException)
                && failure.getCause() != null) failure = failure.getCause();
        return Objects.toString(failure.getMessage(), failure.getClass().getSimpleName());
    }

    interface Operation<T> {
        T apply(CpmFileSystem fs) throws IOException;
    }

    static final class Image {
        final int drive;
        final Path path;
        final FileChannel channel;
        final boolean readOnly;
        final CpmFormat format;

        Image(int drive, Path path, FileChannel channel, boolean readOnly, CpmFormat format) {
            this.drive = drive;
            this.path = path;
            this.channel = channel;
            this.readOnly = readOnly;
            this.format = format;
        }

        <T> T access(Image current, boolean write, Operation<T> operation) throws IOException {
            if (current == null || channel != current.channel || format != current.format) {
                throw new IOException("The mounted image changed. Refresh the file list.");
            }
            if (write && current.readOnly) throw new IOException("The mounted image is write-protected");
            if (channel.size() != format.imageSize()) {
                throw new IOException("Image size does not match " + format.id);
            }
            DriveIO io = DriveIO.forMountedImage(format, channel);
            CpmFileSystem fs = new CpmFileSystem(io);
            fs.validateDirectory();
            T result = operation.apply(fs);
            if (write) io.commit();
            return result;
        }
    }

    static final class Entry {
        final int user;
        final String name;

        Entry(int user, String name) {
            this.user = user;
            this.name = name;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Entry)) return false;
            Entry entry = (Entry) other;
            return user == entry.user && name.equals(entry.name);
        }

        @Override public int hashCode() {
            return Objects.hash(user, name);
        }

        @Override public String toString() {
            return "User " + user + "   " + name;
        }
    }

    private static final class Transfer {
        final Entry entry;
        final byte[] data;

        Transfer(Entry entry, byte[] data) {
            this.entry = entry;
            this.data = data;
        }
    }
}
