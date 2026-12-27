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
package net.emustudio.application.recording;

import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Recordings of one computer. At most one of them is live.
 */
@ThreadSafe
public final class Recordings implements AutoCloseable {
    public static final String EXTENSION = FilePageStore.EXTENSION;

    private final CPU cpu;
    private final CPUContext cpuContext;
    private final MemoryContext<?> memory;
    private final List<Symbol<?>> registers;
    private final RecordingHeader header;
    private final UnaryOperator<OutputStream> fileWrapper;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    @GuardedBy("this")
    private final List<Recording> recordings = new ArrayList<>();
    @GuardedBy("this")
    private final Map<Recording, Path> files = new IdentityHashMap<>();
    @GuardedBy("this")
    private Recorder recorder;
    @GuardedBy("this")
    private Recording active;
    @GuardedBy("this")
    private int counter;

    /**
     * @param computerName name of the computer
     * @param memory       memory of the CPU, or null
     * @param symbols      symbols of plugins; number values are recorded as registers
     */
    public Recordings(String computerName, CPU cpu, CPUContext cpuContext, MemoryContext<?> memory,
                      List<Symbol<?>> symbols) {
        this(computerName, cpu, cpuContext, memory, symbols, UnaryOperator.identity());
    }

    Recordings(String computerName, CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, List<Symbol<?>> symbols,
               UnaryOperator<OutputStream> fileWrapper) {
        this.cpu = Objects.requireNonNull(cpu);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.memory = memory;
        this.registers = symbols.stream()
                .filter(symbol -> !symbol.isFunction() && symbol.getType().isNumber())
                .collect(Collectors.toUnmodifiableList());
        this.header = new RecordingHeader(
                computerName,
                RecordingHeader.addressBits(cpu.getAddressSpaceSize()),
                registers.stream()
                        .map(symbol -> new RecordingHeader.Register(symbol.getName(), symbol.getType().getBits()))
                        .collect(Collectors.toList())
        );
        this.fileWrapper = Objects.requireNonNull(fileWrapper);
    }

    public RecordingHeader getHeader() {
        return header;
    }

    public synchronized List<Recording> getRecordings() {
        return List.copyOf(recordings);
    }

    /**
     * @return the live recording
     */
    public synchronized Optional<Recording> getActive() {
        return Optional.ofNullable(active);
    }

    /**
     * Starts a new recording. It can start while the emulation runs.
     *
     * @param options what to keep
     * @return the recording
     * @throws IOException           if the file cannot be created, or another recording uses it
     * @throws IllegalStateException if another recording is live
     */
    public Recording start(RecordingOptions options) throws IOException {
        Recording recording;
        synchronized (this) {
            if (active != null) {
                throw new IllegalStateException("Another recording is live");
            }
            PageStore store;
            Path file = options.getFile().orElse(null);
            if (options.getKeep() == RecordingOptions.Keep.ALL_TO_FILE) {
                checkNotUsed(file);
                store = FilePageStore.create(file, header, fileWrapper);
            } else {
                store = new MemoryPageStore();
            }
            recording = Recording.live(
                    "Recording " + (++counter), header, store, options.describe(header),
                    options.getKeep() == RecordingOptions.Keep.FIRST ? options.getCount() : Long.MAX_VALUE,
                    options.getKeep() == RecordingOptions.Keep.LAST ? options.getCount() : Long.MAX_VALUE
            );
            Recording started = recording;
            recorder = new Recorder(cpu, cpuContext, memory, registers, recording, options, () -> ended(started));
            active = recording;
            recordings.add(recording);
            if (store instanceof FilePageStore) {
                files.put(recording, file);
            }
            recorder.start();
        }
        notifyListeners();
        return recording;
    }

    /**
     * @param paused true if the live recording should skip instructions
     */
    public void setPaused(boolean paused) {
        getActive().ifPresent(recording -> recording.setPaused(paused));
        notifyListeners();
    }

    /**
     * Stops the live recording.
     *
     * @return future which ends when all pages are kept
     */
    public CompletableFuture<Void> stop() {
        Recording recording;
        synchronized (this) {
            if (active == null) {
                return CompletableFuture.completedFuture(null);
            }
            recording = active;
            recorder.stop();
            recorder = null;
            active = null;
        }
        CompletableFuture<Void> stopped = recording.stop();
        notifyListeners();
        stopped.whenComplete((result, e) -> notifyListeners());
        return stopped;
    }

    /**
     * Opens a recording from a file.
     *
     * @param path the file
     * @return the recording
     * @throws IOException if the file cannot be opened
     */
    public Recording open(Path path) throws IOException {
        FilePageStore.Opened opened = FilePageStore.open(path);
        String name = path.getFileName().toString();
        if (name.endsWith("." + EXTENSION)) {
            name = name.substring(0, name.length() - EXTENSION.length() - 1);
        }
        Recording recording = Recording.finished(name, opened.header, opened.store, path.getFileName().toString(),
                opened.warning);
        synchronized (this) {
            recordings.add(recording);
            files.put(recording, path);
        }
        notifyListeners();
        return recording;
    }

    /**
     * Saves visible steps of a stopped recording to a file.
     *
     * @param recording the recording
     * @param path      the file
     * @throws IOException           if the file cannot be written, or a recording uses it
     * @throws IllegalStateException if the recording is live
     */
    public void save(Recording recording, Path path) throws IOException {
        checkNotUsed(path);
        recording.save(path);
    }

    /**
     * Removes a recording. A live recording is stopped first. A file stays.
     *
     * @param recording the recording
     */
    public void remove(Recording recording) {
        boolean live;
        synchronized (this) {
            live = recording == active;
        }
        if (live) {
            stop();
        }
        synchronized (this) {
            if (!recordings.remove(recording)) {
                return;
            }
            files.remove(recording);
        }
        recording.close();
        notifyListeners();
    }

    /**
     * @param listener called on any thread when recordings change, or when the live recording changes its state
     */
    public void addListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    @Override
    public void close() {
        stop();
        List<Recording> all;
        synchronized (this) {
            all = List.copyOf(recordings);
            recordings.clear();
            files.clear();
        }
        all.forEach(Recording::close);
        listeners.clear();
    }

    // A file which a recording reads cannot be replaced
    private synchronized void checkNotUsed(Path path) throws IOException {
        for (Map.Entry<Recording, Path> entry : files.entrySet()) {
            if (isSameFile(entry.getValue(), path)) {
                throw new IOException("Recording \"" + entry.getKey().getName() + "\" uses file " + path
                        + ". Remove the recording first, or choose another file.");
            }
        }
    }

    private static boolean isSameFile(Path first, Path second) {
        Path a = first.toAbsolutePath().normalize();
        Path b = second.toAbsolutePath().normalize();
        if (a.equals(b)) {
            return true;
        }
        try {
            return Files.exists(a) && Files.exists(b) && Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    private void ended(Recording recording) {
        synchronized (this) {
            if (active != recording) {
                return;
            }
            active = null;
            recorder = null;
        }
        notifyListeners();
        recording.whenStopped().whenComplete((result, e) -> notifyListeners());
    }

    private void notifyListeners() {
        listeners.forEach(Runnable::run);
    }
}
