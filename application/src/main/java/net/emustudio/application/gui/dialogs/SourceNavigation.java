/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.SourceAddressMap;
import net.emustudio.application.gui.debugger.DebuggerPanel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Coordinates view selections; execution state and source editing histories remain their owners'.
 */
final class SourceNavigation implements AutoCloseable {
    private final DebuggerSession session;
    private final TabbedEditor editor;
    private final DebuggerPanel debugger;
    private boolean closed;
    private boolean synchronizing;

    SourceNavigation(DebuggerSession session, TabbedEditor editor, DebuggerPanel debugger) {
        this.session = session;
        this.editor = editor;
        this.debugger = debugger;
        editor.setSourcePositionChanged(this::sourceSelected);
        debugger.setAddressSelectionListener(this::addressSelected);
        debugger.setSourceLookup(this::sourceAt);
        debugger.setSourceFoldBoundaries(() -> session.sourceMappings().map(SourceAddressMap::foldBoundaries).orElseGet(Set::of));
    }

    void programLoaded() {
        if (!closed) editor.currentSourcePosition().ifPresentOrElse(this::sourceSelected, this::current);
    }

    private boolean paused() {
        if (closed) return false;
        try {
            session.requirePaused();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private Optional<SourceAddressMap> current() {
        SourceAddressMap snapshot = session.sourceMappings().orElse(null);
        boolean valid = snapshot != null && !snapshot.sourceFiles().isEmpty() && snapshot.inputsUnchanged();
        if (valid) {
            for (Path file : snapshot.sourceFiles()) {
                if (editor.openSourceText(file).filter(text -> !snapshot.matches(file, text)).isPresent()) {
                    valid = false;
                    break;
                }
            }
        }
        Optional<SourceAddressMap> mapping = valid
                ? session.sourceMappings().filter(current -> current == snapshot)
                : Optional.empty();
        debugger.setSourceMappingsCurrent(mapping.isPresent());
        return mapping;
    }

    private Optional<SourceAddressMap.Location> currentLocation(int address) {
        return current().flatMap(snapshot -> snapshot.sourceAt(address)
                .filter(location -> session.sourceMappings().orElse(null) == snapshot));
    }

    private Optional<SourceCodePosition> sourceAt(int address) {
        if (!paused()) return Optional.empty();
        return currentLocation(address).map(location -> location.position)
                .or(() -> session.annotatedSourceAt(address).filter(this::canJumpToAnnotation));
    }

    private boolean canJumpToAnnotation(SourceCodePosition position) {
        try {
            return !editor.isSourceDirty(Path.of(position.fileName));
        } catch (InvalidPathException invalid) {
            // The navigation action reports invalid paths.
            return true;
        }
    }

    private void sourceSelected(SourceCodePosition position) {
        if (synchronizing || closed) return;
        Optional<SourceAddressMap> snapshot = current();
        if (snapshot.isEmpty() || !paused()) return;
        snapshot.get().addressOf(position).ifPresent(location -> {
            synchronizing = true;
            try {
                debugger.synchronizeSourceAddress(location);
            } finally {
                synchronizing = false;
            }
        });
    }

    private void addressSelected(int address) {
        if (synchronizing || !paused()) return;
        currentLocation(address).ifPresent(location -> {
            synchronizing = true;
            try {
                if (location.instruction)
                    debugger.alignInstructionAddress(location.address);
                editor.synchronizePosition(location.position);
            } finally {
                synchronizing = false;
            }
        });
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        editor.setSourcePositionChanged(position -> {
        });
        debugger.setAddressSelectionListener(address -> {
        });
        debugger.setSourceLookup(address -> Optional.empty());
    }
}
