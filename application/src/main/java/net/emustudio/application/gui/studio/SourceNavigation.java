/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Keeps the cursor of the source editor and the selected address of the debugger at the same place of the program.
 * <p>
 * Addresses of lines come from the source annotations of the last compilation, so files with unsaved changes are ignored.
 */
final class SourceNavigation {
    private final TabbedEditor editor;
    private final AnnotationStore annotations;
    private final IntConsumer showLocation;
    private final AnnotationRefresh annotationListener = new AnnotationRefresh(this::forgetAddresses);
    // file -> line -> lowest address; null if annotations changed
    private Map<Path, Map<Integer, Integer>> addresses;
    private boolean synchronizing;

    /**
     * @param showLocation selects an address in the debugger
     */
    SourceNavigation(TabbedEditor editor, AnnotationStore annotations, IntConsumer showLocation) {
        this.editor = Objects.requireNonNull(editor);
        this.annotations = Objects.requireNonNull(annotations);
        this.showLocation = Objects.requireNonNull(showLocation);
        annotations.addListener(annotationListener);
        editor.setSourcePositionChanged(this::sourceSelected);
    }

    /**
     * Moves the cursor of the editor to the line from which the address was compiled.
     */
    void locationSelected(int location) {
        if (!synchronizing && location >= 0) {
            annotations.findSource(location)
                    .filter(position -> isCurrent(position.getFile()) && Files.isRegularFile(position.getFile()))
                    .ifPresent(position -> synchronize(() -> editor.synchronizePosition(position)));
        }
    }

    private void sourceSelected(SourceCodePosition position) {
        if (!synchronizing && isCurrent(position.getFile())) {
            Integer address = getAddresses()
                    .getOrDefault(normalize(position.getFile()), Map.of())
                    .get(position.getLine());
            if (address != null) {
                synchronize(() -> showLocation.accept(address));
            }
        }
    }

    void dispose() {
        annotations.removeListener(annotationListener);
        editor.setSourcePositionChanged(position -> {
        });
    }

    private boolean isCurrent(Path file) {
        return !editor.isSourceDirty(file);
    }

    private void synchronize(Runnable action) {
        synchronizing = true;
        try {
            action.run();
        } finally {
            synchronizing = false;
        }
    }

    private void forgetAddresses() {
        addresses = null;
    }

    private Map<Path, Map<Integer, Integer>> getAddresses() {
        if (addresses == null) {
            addresses = new HashMap<>();
            for (Annotation annotation : annotations.getAll(Annotations.Kind.SOURCE)) {
                annotation.getSource().ifPresent(source -> addresses
                        .computeIfAbsent(normalize(source.getFile()), file -> new HashMap<>())
                        .merge(source.getLine(), annotation.getStart(), Math::min));
            }
        }
        return addresses;
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }
}
