/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import net.emustudio.plugins.device.mits88dcdd.drive.MountedImage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** CP/M file operations on images mounted by this controller. */
public final class CpmDiskFiles {
    public static final List<String> SUPPORTED_FORMATS = List.of("cpm3-simh", "cpm2-simh");
    private static final Pattern COM_NAME = Pattern.compile("[A-Za-z0-9!#$%&'()@^_`{}~+\\-]{1,8}\\.[cC][oO][mM]");

    private final DriveCollection drives;
    private final MachineControl machineControl;
    private List<CpmFormat> formats;

    public CpmDiskFiles(DriveCollection drives, MachineControl machineControl) {
        this.drives = drives;
        this.machineControl = machineControl;
    }

    public List<Target> writableTargets() {
        List<Target> targets = new ArrayList<>();
        drives.foreach((index, drive) -> {
            mounted(index).filter(target -> !target.image.readOnly && readable(target)).ifPresent(targets::add);
            return null;
        });
        return targets;
    }

    public Optional<Target> mounted(int index) {
        Drive drive = drives.get(index);
        return Optional.ofNullable(drive.getMountedImage()).map(image -> new Target(index, drive, image));
    }

    public boolean compatible(MountedImage image) {
        return format(image).filter(profile -> image.matches(profile) && profile.hasDirectory(image.size)).isPresent();
    }

    private boolean readable(Target target) {
        if (!compatible(target.image) || !Files.isWritable(target.image.path)) return false;
        try {
            target.drive.accessCpmImage(target.image, requireFormat(target.image), false, files -> {
                files.validateDirectory();
                return null;
            });
            return true;
        } catch (IOException | UncheckedIOException | IllegalArgumentException excluded) {
            return false;
        }
    }

    public List<FileEntry> list(Target target) throws IOException {
        return target.drive.accessCpmImage(target.image, requireFormat(target.image), false, files -> {
            files.validateDirectory();
            return files.listValidFiles().map(file -> new FileEntry(file.status & 0xFF, file.getFileName()))
                    .distinct().sorted(Comparator.comparingInt((FileEntry entry) -> entry.user).thenComparing(entry -> entry.name))
                    .collect(Collectors.toList());
        });
    }

    public CompletableFuture<Void> save(Target target, String input, byte[] program) {
        String filename = input.strip();
        if (!COM_NAME.matcher(filename).matches()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Enter a CP/M filename such as HELLO.COM"));
        }
        String name = filename.toUpperCase(Locale.ROOT);
        return mutate(target, files -> {
            files.writeUserZeroFile(name, program);
            return null;
        });
    }

    public CompletableFuture<Void> delete(Target target, FileEntry file) {
        return mutate(target, files -> {
            files.removeFile(file.user, file.name);
            return null;
        });
    }

    private CompletableFuture<Void> mutate(Target target, Drive.CpmOperation<Void> operation) {
        return machineControl.mutate(() -> {
            if (machineControl.isTimedRunning()) throw new IllegalStateException("Pause CPU first");
            try {
                if (drives.getCurrentDrive().filter(Drive::isGuestWriteInProgress).isPresent()) {
                    throw new IOException("Guest sector write is in progress");
                }
                target.drive.accessCpmImage(target.image, requireFormat(target.image), true, files -> {
                    files.validateDirectory();
                    return operation.apply(files);
                });
            } catch (IOException failure) {
                throw new UncheckedIOException(failure.getMessage(), failure);
            }
        });
    }

    private synchronized Optional<CpmFormat> format(MountedImage image) {
        if (image.format == null || !SUPPORTED_FORMATS.contains(image.format)) return Optional.empty();
        if (formats == null) formats = CpmFormat.load(CpmFormat.defaultPath());
        return formats.stream().filter(format -> format.id.equals(image.format)).findFirst();
    }

    private CpmFormat requireFormat(MountedImage image) throws IOException {
        return format(image).orElseThrow(() -> new IOException("Select a supported CP/M format for the mounted image"));
    }

    public static String errorMessage(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof UncheckedIOException)
                && cause.getCause() != null) cause = cause.getCause();
        return Objects.toString(cause.getMessage(), cause.getClass().getSimpleName());
    }

    public static final class Target {
        public final MountedImage image;
        private final int index;
        private final Drive drive;

        private Target(int index, Drive drive, MountedImage image) {
            this.index = index;
            this.drive = drive;
            this.image = image;
        }

        @Override public boolean equals(Object other) {
            return other instanceof Target && ((Target) other).image == image;
        }

        @Override public int hashCode() {
            return System.identityHashCode(image);
        }

        @Override public String toString() {
            return (char) ('A' + index) + ": " + image.path.getFileName();
        }
    }

    public static final class FileEntry {
        public final int user;
        public final String name;

        public FileEntry(int user, String name) {
            this.user = user;
            this.name = name;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof FileEntry)) return false;
            FileEntry file = (FileEntry) other;
            return user == file.user && name.equals(file.name);
        }

        @Override public int hashCode() {
            return Objects.hash(user, name);
        }

        @Override public String toString() {
            return "User " + user + "   " + name;
        }
    }
}
