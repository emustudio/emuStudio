/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.emustudio.application.DaemonThreads;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * What the user prepared for debugging of one virtual computer: watches, breakpoints and comments. It is read when the
 * computer is opened, and saved soon after each change to a TOML file, apart from the configuration of the computer:
 * <pre>
 * watches = ["hex(pc)", "a + 1"]
 * breakpoints = [256]
 *
 * [[annotations]]
 * address = 16
 * end = 32            # address after the last one
 * text = "Main loop"
 * color = "#0A64FF"   # if the user chose one
 * </pre>
 * Annotations of plugins are not saved, because the plugins add them again. There is no file if there is nothing to save.
 */
@ThreadSafe
public final class DebuggerState implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(DebuggerState.class);
    private static final long SAVE_DELAY_MILLIS = 500;

    private static final String WATCHES = "watches";
    private static final String BREAKPOINTS = "breakpoints";
    private static final String ANNOTATIONS = "annotations";
    private static final String ADDRESS = "address";
    private static final String END = "end";
    private static final String TEXT = "text";
    private static final String COLOR = "color";

    private final Path file;
    private final AnnotationStore annotations;
    private final AnnotationListener listener = new AnnotationListener() {
        @Override
        public void added(Annotation annotation) {
            annotationChanged(annotation);
        }

        @Override
        public void removed(Annotation annotation) {
            annotationChanged(annotation);
        }
    };
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            DaemonThreads.named("emuStudio-debugger-state")
    );

    @GuardedBy("this")
    private List<String> watches = List.of();
    @GuardedBy("this")
    private boolean saving;
    @GuardedBy("this")
    private boolean changed;
    @GuardedBy("this")
    private boolean closed;

    private DebuggerState(Path file, AnnotationStore annotations, boolean saving) {
        this.file = Objects.requireNonNull(file);
        this.annotations = Objects.requireNonNull(annotations);
        this.saving = saving;
    }

    /**
     * Reads the state and adds breakpoints and comments to the annotations. If the file cannot be read, the state is empty,
     * and the file is kept with the extension {@code .bak}.
     *
     * @param file             file with the state; it does not have to exist
     * @param annotations      annotations of the computer
     * @param addressSpaceSize breakpoints and comments behind the last address are skipped
     * @param saving           if false, the file is neither read nor changed, see {@link #setSaving(boolean)}
     * @return the state, which saves changes until it is closed
     */
    public static DebuggerState open(Path file, AnnotationStore annotations, int addressSpaceSize, boolean saving) {
        DebuggerState state = new DebuggerState(file, annotations, saving);
        if (saving) {
            state.load(addressSpaceSize);
        }
        annotations.addListener(state.listener);
        return state;
    }

    /**
     * Turns saving on or off. When it is turned on, the current state replaces the saved one.
     *
     * @param saving false to keep the file as it is, even if the last changes are not saved yet
     */
    public synchronized void setSaving(boolean saving) {
        if (this.saving != saving) {
            this.saving = saving;
            changed = false;
            saveLater();
        }
    }

    /**
     * @return expressions of watches, in their order
     */
    public synchronized List<String> getWatches() {
        return watches;
    }

    /**
     * Saves other watches.
     *
     * @param watches expressions of all watches, in their order
     */
    public synchronized void setWatches(List<String> watches) {
        if (!this.watches.equals(watches)) {
            this.watches = List.copyOf(watches);
            saveLater();
        }
    }

    /**
     * Saves changes which are not saved yet. Later changes are not saved.
     */
    @Override
    public void close() {
        annotations.removeListener(listener);
        synchronized (this) {
            closed = true;
        }
        worker.shutdownNow();
        save();
    }

    private void annotationChanged(Annotation annotation) {
        if (isSaved(annotation)) {
            saveLater();
        }
    }

    private static boolean isSaved(Annotation annotation) {
        return annotation.getPluginId().isEmpty() && (annotation.getKind() == Annotations.Kind.COMMENT
                || annotation.getKind() == Annotations.Kind.BREAKPOINT);
    }

    private synchronized void saveLater() {
        if (saving && !changed && !closed) {
            changed = true;
            worker.schedule(this::save, SAVE_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void save() {
        if (!changed) {
            return;
        }
        changed = false;
        try {
            Config config = toConfig();
            if (config.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, TomlFormat.instance().createWriter().writeToString(config));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Watches, breakpoints and annotations cannot be saved to {}", file, e);
        }
    }

    @GuardedBy("this")
    private Config toConfig() {
        Config config = TomlFormat.newConfig();
        if (!watches.isEmpty()) {
            config.set(WATCHES, watches);
        }
        List<Integer> breakpoints = new ArrayList<>();
        for (Annotation breakpoint : annotations.getAll(Annotations.Kind.BREAKPOINT)) {
            if (isSaved(breakpoint)) {
                breakpoints.add(breakpoint.getStart());
            }
        }
        if (!breakpoints.isEmpty()) {
            config.set(BREAKPOINTS, breakpoints);
        }
        List<Config> comments = new ArrayList<>();
        for (Annotation comment : annotations.getAll(Annotations.Kind.COMMENT)) {
            if (isSaved(comment)) {
                Config item = config.createSubConfig();
                item.set(ADDRESS, comment.getStart());
                item.set(END, comment.getEnd());
                item.set(TEXT, comment.getText());
                annotations.getColor(comment).ifPresent(
                        color -> item.set(COLOR, String.format("#%06X", color.getRGB() & 0xFFFFFF))
                );
                comments.add(item);
            }
        }
        if (!comments.isEmpty()) {
            config.set(ANNOTATIONS, comments);
        }
        return config;
    }

    private synchronized void load(int addressSpaceSize) {
        if (!Files.exists(file)) {
            return;
        }
        Config config;
        try {
            config = TomlFormat.instance().createParser().parse(Files.readString(file));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Watches, breakpoints and annotations cannot be read from {}", file, e);
            backUp();
            return;
        }
        List<String> loaded = new ArrayList<>();
        forEach(config, WATCHES, watch -> loaded.add((String) watch));
        watches = List.copyOf(loaded);
        forEach(config, BREAKPOINTS, item -> {
            int address = ((Number) item).intValue();
            requireAddresses(address + 1, addressSpaceSize);
            annotations.setUserBreakpoint(address, true);
        });
        forEach(config, ANNOTATIONS, item -> {
            Config comment = (Config) item;
            int start = comment.getInt(ADDRESS);
            int end = comment.getIntOrElse(END, start + 1);
            requireAddresses(end, addressSpaceSize);
            String color = comment.get(COLOR);
            annotations.add(
                    Annotation.ofUser(start, end, Annotations.Kind.COMMENT, comment.getOrElse(TEXT, "")),
                    (color == null) ? null : Color.decode(color)
            );
        });
    }

    private void forEach(Config config, String key, Consumer<Object> action) {
        Object value = config.get(key);
        if (value == null) {
            return;
        }
        if (!(value instanceof List)) {
            LOGGER.warn("Skipping {} in {}: it is not a list", key, file);
            return;
        }
        for (Object item : (List<?>) value) {
            try {
                action.accept(item);
            } catch (RuntimeException e) {
                LOGGER.warn("Skipping an invalid item of {} in {}: {} ({})", key, file, item, e.getMessage());
            }
        }
    }

    private static void requireAddresses(int end, int addressSpaceSize) {
        if (end > addressSpaceSize) {
            throw new IllegalArgumentException("it is behind the last address");
        }
    }

    private void backUp() {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Cannot back up {}", file, e);
        }
    }
}
