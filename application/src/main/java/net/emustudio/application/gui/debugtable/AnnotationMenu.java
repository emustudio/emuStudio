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
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.ui.Dialogs;

import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Lets the user change his breakpoints and comments in the debugger: by a context menu, or by a double click on the
 * comment.
 */
public final class AnnotationMenu extends MouseAdapter {
    private final JTable table;
    private final DebugTableModel model;
    private final AnnotationStore annotations;
    private final Dialogs dialogs;
    private final boolean breakpointsSupported;

    private AnnotationMenu(JTable table, DebugTableModel model, AnnotationStore annotations, Dialogs dialogs,
                           boolean breakpointsSupported) {
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
        this.annotations = Objects.requireNonNull(annotations);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.breakpointsSupported = breakpointsSupported;
    }

    public static void install(JTable table, DebugTableModel model, AnnotationStore annotations, Dialogs dialogs,
                               boolean breakpointsSupported) {
        table.addMouseListener(new AnnotationMenu(table, model, annotations, dialogs, breakpointsSupported));
    }

    @Override
    public void mousePressed(MouseEvent e) {
        showMenu(e);
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        showMenu(e);
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        int row = table.rowAtPoint(e.getPoint());
        int column = table.columnAtPoint(e.getPoint());
        if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && row >= 0 && column >= 0
                && table.convertColumnIndexToModel(column) == model.getCommentColumn()) {
            int location = model.getLocationAt(row);
            if (location >= 0) {
                editComment(location);
            }
        }
    }

    private void showMenu(MouseEvent e) {
        if (!e.isPopupTrigger() || !table.isEnabled()) {
            return;
        }
        int row = table.rowAtPoint(e.getPoint());
        int location = (row < 0) ? -1 : model.getLocationAt(row);
        if (location < 0) {
            return;
        }
        table.setRowSelectionInterval(row, row);
        createMenu(location).show(table, e.getX(), e.getY());
    }

    private JPopupMenu createMenu(int location) {
        JPopupMenu menu = new JPopupMenu();
        if (breakpointsSupported) {
            boolean present = annotations.contains(location, Annotations.Kind.BREAKPOINT);
            boolean mine = annotations.get(location, location + 1).stream()
                    .anyMatch(a -> a.getKind() == Annotations.Kind.BREAKPOINT && AnnotationOwners.isUser(a));
            JMenuItem breakpoint = new JMenuItem(present ? "Remove breakpoint" : "Add breakpoint");
            breakpoint.addActionListener(e -> annotations.setUserBreakpoint(location, !present));
            if (present && !mine) {
                breakpoint.setEnabled(false);
                breakpoint.setToolTipText("Only the plugin which added the breakpoint can remove it");
            }
            menu.add(breakpoint);
            menu.addSeparator();
        }
        Optional<String> comment = annotations.getUserComment(location);
        JMenuItem edit = new JMenuItem(comment.isPresent() ? "Edit comment..." : "Add comment...");
        edit.addActionListener(e -> editComment(location));
        JMenuItem remove = new JMenuItem("Remove comment");
        remove.setEnabled(comment.isPresent());
        remove.addActionListener(e -> annotations.setUserComment(location, ""));
        menu.add(edit);
        menu.add(remove);
        return menu;
    }

    private void editComment(int location) {
        String initial = annotations.getUserComment(location).orElse("");
        dialogs.readString("Your comment at " + model.formatAddress(location) + ":", "Comment", initial)
                .ifPresent(text -> annotations.setUserComment(location, text));
    }
}
