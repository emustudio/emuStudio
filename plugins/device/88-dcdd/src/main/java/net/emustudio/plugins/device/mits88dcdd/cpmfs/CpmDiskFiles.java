/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.plugins.device.cpmfs.CpmFormat;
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
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** CP/M file operations on images mounted by this controller. */
public final class CpmDiskFiles {
    private static final Pattern COM_NAME = Pattern.compile("[A-Za-z0-9!#$%&'()@^_`{}~+\\-]{1,8}\\.[cC][oO][mM]");

    private final DriveCollection drives;
    private final MachineControl machineControl;
    private List<CpmFormat> formats;

    public CpmDiskFiles(DriveCollection drives, MachineControl machineControl) {
        this.drives = drives;
        this.machineControl = machineControl;
    }

    public List<MountedImage> writableTargets() {
        List<MountedImage> targets = new ArrayList<>();
        for (Drive drive : drives) {
            MountedImage image = drive.getMountedImage();
            if (image != null && isWritableCpmImage(image)) targets.add(image);
        }
        return targets;
    }

    public MountedImage mounted(int index) {
        return drives.get(index).getMountedImage();
    }

    private boolean isWritableCpmImage(MountedImage target) {
        if (target.readOnly || !Files.isWritable(target.path)) return false;
        try {
            access(target, false, files -> null);
            return true;
        } catch (IOException | UncheckedIOException | IllegalArgumentException excluded) {
            return false;
        }
    }

    public List<FileEntry> list(MountedImage target) throws IOException {
        return access(target, false, files -> files.listValidFiles()
                .map(file -> new FileEntry(file.status & 0xFF, file.getFileName()))
                .distinct()
                .sorted(Comparator.comparingInt((FileEntry entry) -> entry.user).thenComparing(entry -> entry.name))
                .collect(Collectors.toList()));
    }

    public CompletableFuture<Void> save(MountedImage target, String input, byte[] program) {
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

    public CompletableFuture<Void> delete(MountedImage target, FileEntry file) {
        return mutate(target, files -> {
            files.removeFile(file.user, file.name);
            return null;
        });
    }

    private CompletableFuture<Void> mutate(MountedImage target, Drive.CpmOperation<Void> operation) {
        return machineControl.runWhilePaused(() -> {
            if (machineControl.isTimedRunning()) throw new IllegalStateException("Pause CPU first");
            try {
                if (drives.getCurrentDrive().filter(Drive::isGuestWriteInProgress).isPresent()) {
                    throw new IOException("Guest sector write is in progress");
                }
                access(target, true, operation);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure.getMessage(), failure);
            }
        });
    }

    private <T> T access(MountedImage target, boolean write, Drive.CpmOperation<T> operation) throws IOException {
        return drives.get(target.driveIndex).accessCpmImage(target, requireFormat(target), write, files -> {
            files.validateDirectory();
            return operation.apply(files);
        });
    }

    public List<String> formatIds() {
        return formats().stream().map(format -> format.id).collect(Collectors.toList());
    }

    private synchronized List<CpmFormat> formats() {
        if (formats == null) formats = CpmFormat.load(CpmFormat.defaultPath());
        return formats;
    }

    private CpmFormat requireFormat(MountedImage image) throws IOException {
        if (image.format != null) {
            for (CpmFormat format : formats()) {
                if (format.id.equals(image.format)) return format;
            }
        }
        throw new IOException("Select a supported CP/M format for the mounted image");
    }

    public static String errorMessage(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof UncheckedIOException)
                && cause.getCause() != null) cause = cause.getCause();
        return Objects.toString(cause.getMessage(), cause.getClass().getSimpleName());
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
