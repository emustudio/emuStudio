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
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.Constants;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

/**
 * Lists all breakpoints, also those of plugins. The user adds and removes his own, and jumps to any of them. The list
 * follows changes, also while the CPU runs.
 */
public class BreakpointDialog extends JDialog {
    private static final String TITLE = "Breakpoints";
    private static final String[] COLUMNS = {"Address", "Label", "Source", "Set by", "Note"};

    private final AnnotationStore annotations;
    private final AnnotationOwners owners;
    private final EmulationController controller;
    private final Dialogs dialogs;
    private final IntFunction<String> formatAddress;
    private final int addressSpaceSize;
    private final Runnable afterJump;
    private final AnnotationRefresh refresh = new AnnotationRefresh(this::reload);

    private final List<Row> rows = new ArrayList<>();
    private final RowsModel model = new RowsModel();
    private final JTable table = new JTable(model);
    private final JButton btnRemove = new JButton("Remove");
    private final JButton btnJump = new JButton("Jump");

    /**
     * @param formatAddress    formats an address as the debugger does
     * @param addressSpaceSize number of addresses of the CPU
     * @param afterJump        called in the event dispatch thread after the CPU jumped to a breakpoint
     */
    public BreakpointDialog(Window parent, AnnotationStore annotations, AnnotationOwners owners,
                            EmulationController controller, Dialogs dialogs, IntFunction<String> formatAddress,
                            int addressSpaceSize, Runnable afterJump) {
        super(parent, TITLE, ModalityType.MODELESS);
        this.annotations = Objects.requireNonNull(annotations);
        this.owners = Objects.requireNonNull(owners);
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.formatAddress = Objects.requireNonNull(formatAddress);
        this.addressSpaceSize = addressSpaceSize;
        this.afterJump = Objects.requireNonNull(afterJump);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        annotations.addListener(refresh);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                annotations.removeListener(refresh);
            }
        });
        reload();
        pack();
        setLocationRelativeTo(parent);
    }

    private JPanel createContent() {
        JLabel lblHint = new JLabel(
                "<html><body style='width: 420px'>The CPU stops before an instruction with a breakpoint. You can "
                        + "remove only your own breakpoints.</body></html>"
        );
        lblHint.setForeground(Constants.HINT_COLOR);

        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setFillsViewportHeight(true);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                        && table.rowAtPoint(e.getPoint()) >= 0) {
                    jump();
                }
            }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(110);
        table.getColumnModel().getColumn(4).setPreferredWidth(140);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(560, 220));

        JButton btnAdd = new JButton("Add...");
        JButton btnClose = new JButton("Close");
        btnAdd.addActionListener(e -> add());
        btnRemove.addActionListener(e -> remove());
        btnJump.addActionListener(e -> jump());
        btnJump.setToolTipText("Make the instruction at the breakpoint the next one");
        btnClose.addActionListener(e -> dispose());

        JPanel edit = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 0));
        edit.add(btnAdd);
        edit.add(btnRemove);
        edit.add(btnJump);
        JPanel close = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        close.add(btnClose);
        JPanel buttons = new JPanel(new BorderLayout());
        buttons.add(edit, BorderLayout.WEST);
        buttons.add(close, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(lblHint, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        return content;
    }

    private void reload() {
        List<Annotation> selected = selectedBreakpoints();
        rows.clear();
        for (Annotation breakpoint : annotations.getAll(Annotations.Kind.BREAKPOINT)) {
            rows.add(new Row(breakpoint, annotations.get(breakpoint.getStart(), breakpoint.getStart() + 1)));
        }
        model.fireTableDataChanged();
        for (int i = 0; i < rows.size(); i++) {
            Annotation breakpoint = rows.get(i).breakpoint;
            if (selected.stream().anyMatch(a -> a == breakpoint)) {
                table.addRowSelectionInterval(i, i);
            }
        }
        updateButtons();
    }

    private List<Annotation> selectedBreakpoints() {
        List<Annotation> selected = new ArrayList<>();
        for (int row : table.getSelectedRows()) {
            selected.add(rows.get(table.convertRowIndexToModel(row)).breakpoint);
        }
        return selected;
    }

    private void updateButtons() {
        List<Annotation> selected = selectedBreakpoints();
        boolean anyMine = selected.stream().anyMatch(AnnotationOwners::isUser);
        btnRemove.setEnabled(anyMine);
        btnRemove.setToolTipText((anyMine || selected.isEmpty())
                ? null
                : "Only the plugin which added the breakpoint can remove it");
        btnJump.setEnabled(selected.size() == 1);
    }

    private void add() {
        dialogs.readInteger("Address:", "Add breakpoint", 0).ifPresent(address -> {
            if (address < 0 || address >= addressSpaceSize) {
                dialogs.showError("The address must be from 0 to " + formatAddress.apply(addressSpaceSize - 1) + ".",
                        "Add breakpoint");
            } else {
                annotations.setUserBreakpoint(address, true);
            }
        });
    }

    private void remove() {
        selectedBreakpoints().stream().filter(AnnotationOwners::isUser).forEach(annotations::remove);
    }

    private void jump() {
        List<Annotation> selected = selectedBreakpoints();
        if (selected.size() != 1) {
            return;
        }
        controller.setInstructionLocation(selected.get(0).getStart()).whenComplete(
                (result, error) -> SwingUtilities.invokeLater(() -> {
                    if (error == null) {
                        afterJump.run();
                    } else {
                        Throwable cause = (error instanceof CompletionException) ? error.getCause() : error;
                        dialogs.showError("Cannot jump: " + cause.getMessage(), TITLE);
                    }
                })
        );
    }

    private final class Row {
        final Annotation breakpoint;
        final String address;
        final String label;
        final String source;

        Row(Annotation breakpoint, List<Annotation> atStart) {
            this.breakpoint = breakpoint;
            int start = breakpoint.getStart();
            this.address = (breakpoint.getEnd() - start > 1)
                    ? formatAddress.apply(start) + " - " + formatAddress.apply(breakpoint.getEnd() - 1)
                    : formatAddress.apply(start);
            this.label = atStart.stream()
                    .filter(a -> a.getKind() == Annotations.Kind.LABEL && !a.getText().isBlank())
                    .map(Annotation::getText)
                    .collect(Collectors.joining(", "));
            this.source = atStart.stream()
                    .filter(a -> a.getKind() == Annotations.Kind.SOURCE)
                    .flatMap(a -> a.getSource().stream())
                    .findFirst()
                    .map(BreakpointDialog::describe)
                    .orElse("");
        }
    }

    private static String describe(SourceCodePosition position) {
        Path name = position.getFile().getFileName();
        return ((name == null) ? position.getFile() : name) + ":" + position.getLine();
    }

    private final class RowsModel extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            Row row = rows.get(rowIndex);
            switch (columnIndex) {
                case 0:
                    return row.address;
                case 1:
                    return row.label;
                case 2:
                    return row.source;
                case 3:
                    return owners.nameOf(row.breakpoint);
                default:
                    return row.breakpoint.getText();
            }
        }
    }
}
