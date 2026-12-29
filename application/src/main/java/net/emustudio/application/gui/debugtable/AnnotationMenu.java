/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Lets the user change his breakpoints and annotations in the debugger, and go to the source code of an instruction: by a
 * context menu, or by a double click on the comment or on the instruction.
 */
public final class AnnotationMenu extends MouseAdapter {
    private static final int MAX_NAME_LENGTH = 30;

    private final JTable table;
    private final DebugTableModel model;
    private final AnnotationStore annotations;
    private final AnnotationEditor editor;
    private final boolean breakpointsSupported;
    private final Consumer<SourceCodePosition> showSource;

    private AnnotationMenu(JTable table, DebugTableModel model, AnnotationStore annotations, AnnotationEditor editor,
                           boolean breakpointsSupported, Consumer<SourceCodePosition> showSource) {
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
        this.annotations = Objects.requireNonNull(annotations);
        this.editor = Objects.requireNonNull(editor);
        this.breakpointsSupported = breakpointsSupported;
        this.showSource = Objects.requireNonNull(showSource);
    }

    /**
     * @param showSource shows a position in the source code
     */
    public static void install(JTable table, DebugTableModel model, AnnotationStore annotations, AnnotationEditor editor,
                               boolean breakpointsSupported, Consumer<SourceCodePosition> showSource) {
        table.addMouseListener(
                new AnnotationMenu(table, model, annotations, editor, breakpointsSupported, showSource)
        );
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
        if (e.isConsumed() || e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e) || !table.isEnabled()
                || row < 0 || column < 0) {
            return;
        }
        int location = model.getLocationAt(row);
        if (location < 0) {
            return;
        }
        int modelColumn = table.convertColumnIndexToModel(column);
        if (modelColumn == model.getCommentColumn()) {
            annotations.getUserComments(location).stream().findFirst()
                    .ifPresentOrElse(editor::edit, () -> editor.add(location));
        } else if (model.isInstructionColumn(modelColumn)) {
            annotations.findSource(location).ifPresent(showSource);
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
        table.changeSelection(row, 0, false, false);
        createMenu(row, location).show(table, e.getX(), e.getY());
    }

    private JPopupMenu createMenu(int row, int location) {
        JPopupMenu menu = new JPopupMenu();
        Optional<SourceCodePosition> position = annotations.findSource(location);
        JMenuItem source = new JMenuItem("Go to source code");
        source.setEnabled(position.isPresent());
        source.setToolTipText(position.map(AnnotationMenu::describe)
                .orElse("The compiler did not say from which source code the instruction is"));
        source.addActionListener(e -> position.ifPresent(showSource));
        menu.add(source);
        menu.addSeparator();
        if (model.isFolded(row) || model.isInExpanded(row)) {
            JMenuItem repeats = new JMenuItem(
                    model.isFolded(row) ? "Expand repeated instructions" : "Collapse repeated instructions"
            );
            repeats.addActionListener(e -> model.toggleRepeats(row));
            menu.add(repeats);
            menu.addSeparator();
        }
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
        JMenuItem add = new JMenuItem("Add annotation...");
        add.addActionListener(e -> editor.add(location));
        menu.add(add);
        List<Annotation> comments = annotations.getUserComments(location);
        for (Annotation comment : comments) {
            String name = (comments.size() == 1) ? "annotation" : name(comment);
            JMenuItem edit = new JMenuItem("Edit " + name + "...");
            edit.addActionListener(e -> editor.edit(comment));
            JMenuItem remove = new JMenuItem("Remove " + name);
            remove.addActionListener(e -> annotations.remove(comment));
            menu.add(edit);
            menu.add(remove);
        }
        return menu;
    }

    private String name(Annotation comment) {
        String text = comment.getText();
        if (text.isBlank()) {
            return model.formatAddress(comment.getStart()) + " - " + model.formatAddress(comment.getEnd() - 1);
        }
        return '"' + (text.length() > MAX_NAME_LENGTH ? text.substring(0, MAX_NAME_LENGTH) + "\u2026" : text) + '"';
    }

    private static String describe(SourceCodePosition position) {
        return position.getFile() + ":" + position.getLine();
    }
}
