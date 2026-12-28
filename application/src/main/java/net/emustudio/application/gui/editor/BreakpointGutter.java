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
package net.emustudio.application.gui.editor;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import org.fife.ui.rtextarea.Gutter;
import org.fife.ui.rtextarea.IconRowHeader;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Marks source lines which have a breakpoint in the margin of the editor. A click in the margin adds or removes a
 * breakpoint of the user at the address of the line.
 * <p>
 * Addresses of lines come from the source annotations of the last compilation, so they are correct until the file is
 * changed.
 */
final class BreakpointGutter {
    private static final Icon ICON = new ImageIcon(
            BreakpointGutter.class.getResource("/net/emustudio/application/gui/dialogs/breakpoint.png")
    );

    private final RTextScrollPane scrollPane;
    private final RTextArea textArea;
    private final Supplier<Optional<File>> currentFile;
    private final AnnotationStore annotations;
    private final AnnotationOwners owners;
    // line (from 0) -> lowest address
    private final Map<Integer, Integer> lineAddresses = new HashMap<>();

    BreakpointGutter(RTextScrollPane scrollPane, RTextArea textArea, Supplier<Optional<File>> currentFile,
                     AnnotationStore annotations, AnnotationOwners owners) {
        this.scrollPane = Objects.requireNonNull(scrollPane);
        this.textArea = Objects.requireNonNull(textArea);
        this.currentFile = Objects.requireNonNull(currentFile);
        this.annotations = Objects.requireNonNull(annotations);
        this.owners = Objects.requireNonNull(owners);

        scrollPane.setIconRowHeaderEnabled(true);
        for (Component component : scrollPane.getGutter().getComponents()) {
            if (component instanceof IconRowHeader) {
                component.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        clicked(e);
                    }
                });
            }
        }
        annotations.addListener(new AnnotationRefresh(this::refresh));
        refresh();
    }

    /**
     * Reads the addresses of lines and marks breakpoints again. Call it after another file is opened.
     */
    void refresh() {
        Gutter gutter = scrollPane.getGutter();
        gutter.removeAllTrackingIcons();
        lineAddresses.clear();
        Optional<Path> file = currentFile.get().map(f -> normalize(f.toPath()));
        if (file.isEmpty()) {
            return;
        }
        for (Annotation annotation : annotations.getAll(Annotations.Kind.SOURCE)) {
            annotation.getSource()
                    .filter(source -> normalize(source.getFile()).equals(file.get()))
                    .ifPresent(source -> lineAddresses.merge(source.getLine() - 1, annotation.getStart(), Math::min));
        }
        lineAddresses.forEach((line, address) -> {
            if (annotations.contains(address, Annotations.Kind.BREAKPOINT)) {
                String tip = owners.describeBreakpoint(annotations.get(address, address + 1));
                try {
                    gutter.addLineTrackingIcon(line, ICON, tip);
                } catch (BadLocationException ignored) {
                    // the file is shorter than when it was compiled
                }
            }
        });
    }

    private void clicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) {
            return;
        }
        Point point = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), textArea);
        Integer address;
        try {
            int line = textArea.getLineOfOffset(textArea.viewToModel2D(new Point(0, point.y)));
            address = lineAddresses.get(line);
        } catch (BadLocationException ex) {
            address = null;
        }
        boolean changed = (address != null)
                && annotations.setUserBreakpoint(address, !annotations.contains(address, Annotations.Kind.BREAKPOINT));
        if (!changed) {
            UIManager.getLookAndFeel().provideErrorFeedback(textArea);
        }
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }
}
