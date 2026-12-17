/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.debugger.DebuggerWidgets.Operation;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.debugger.DebuggerWidgets.*;

/**
 * Annotation search field with a popup result list, plus the annotation toolbar actions.
 * Activating a result navigates to its address; previewing with arrow keys does not.
 */
final class AnnotationSearchPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnnotationSearchPanel.class);

    private final DebuggerSession session;
    private final AnnotationEditor editor;
    private final IntSupplier inspectedAddress;
    private final Consumer<MemoryAnnotations.Entry> showAnnotation;
    private final JTextField filter;
    private final JPopupMenu results = new JPopupMenu();
    private final JPanel resultCards = new JPanel(new CardLayout());
    private final JLabel empty = new JLabel("", SwingConstants.CENTER);
    private final DefaultListModel<MemoryAnnotations.Entry> rows = new DefaultListModel<>();
    private final JList<MemoryAnnotations.Entry> list = new JList<>(rows);
    private final JButton add, edit, delete, openAnnotations, saveAnnotations;
    private boolean closed;

    AnnotationSearchPanel(EmuStudioGui gui, DebuggerSession session, AnnotationEditor editor,
                          JToolBar tools,
                          IntSupplier inspectedAddress, Consumer<MemoryAnnotations.Entry> showAnnotation) {
        this.session = Objects.requireNonNull(session);
        this.editor = Objects.requireNonNull(editor);
        this.inspectedAddress = Objects.requireNonNull(inspectedAddress);
        this.showAnnotation = Objects.requireNonNull(showAnnotation);
        filter = gui.searchField("Search annotations", 14,
                "/net/emustudio/application/gui/icons/inspection/search-annotations.png");
        list.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        list.setCellRenderer(new AnnotationRenderer());
        list.getAccessibleContext().setAccessibleName("Annotations");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(event -> updateState());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = list.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && row >= 0
                        && list.getCellBounds(row, row).contains(event.getPoint()))
                    run(AnnotationSearchPanel.this::activate);
            }
        });
        resultCards.add(gui.scrollPane(list), "list");
        resultCards.add(empty, "empty");
        results.setLayout(new BorderLayout());
        results.add(resultCards, BorderLayout.CENTER);
        results.setPreferredSize(new Dimension(320, 200));
        results.setFocusable(false);
        filter.setComponentPopupMenu(results);
        EmuStudioGui.onTextChange(() -> {
            if (closed) return;
            refresh();
            if (filter.isShowing() && filter.hasFocus()) showResults();
        }, filter);
        filter.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (!closed && SwingUtilities.isLeftMouseButton(event) && filter.isShowing()) showResults();
            }
        });
        filter.addActionListener(event -> run(this::activate));
        bindSearchKey(filter, "DOWN", () -> move(1));
        bindSearchKey(filter, "UP", () -> move(-1));
        bindSearchKey(filter, "ESCAPE", () -> results.setVisible(false));
        bindSearchKey(list, "ENTER", this::activate);
        bindSearchKey(list, "ESCAPE", () -> {
            results.setVisible(false);
            filter.requestFocusInWindow();
        });

        add = button(gui, "add-annotation", "Annotate inspected address", () -> {
            editor.showDialog(inspectedAddress.getAsInt(), "New annotation", null);
            refresh();
        });
        edit = button(gui, "edit-annotation", "Edit selected annotation", () -> {
            MemoryAnnotations.Entry entry = list.getSelectedValue();
            if (entry != null) editor.showDialog(entry.start, "Edit annotation", AnnotationEditor.editable(entry));
            refresh();
        });
        delete = button(gui, "remove-annotation", "Delete selected annotation", () -> {
            MemoryAnnotations.Entry entry = list.getSelectedValue();
            if (entry == null) return;
            if (!confirm(String.format("Delete annotation at %04X?", entry.start), "Delete annotation")) return;
            session.editAnnotations(annotations -> annotations.remove(AnnotationEditor.editable(entry)));
            refresh();
            editor.load(entry.start);
        });
        openAnnotations = button(gui, "open-annotations", "Open annotations", () -> {
            Path path = choose(false);
            if (path == null) return;
            int skipped = session.importAnnotations(path);
            refresh();
            editor.reload();
            if (skipped > 0) LOGGER.warn("Skipped {} invalid annotation(s).", skipped);
        });
        saveAnnotations = button(gui, "save-annotations", "Save annotations", () -> {
            Path path = choose(true);
            if (path != null && (!Files.exists(path) || confirm("Replace existing file?", "Save annotations")))
                session.exportAnnotations(path);
        });
        tools.add(filter, "growx, pushx, wmin 160");
        tools.addSeparator();
        tools.add(add);
        tools.add(edit);
        tools.add(delete);
        tools.addSeparator();
        tools.add(openAnnotations);
        tools.add(saveAnnotations);
        refresh();
    }

    private JButton button(EmuStudioGui gui, String icon, String tooltip, Operation operation) {
        return gui.toolbarButton(event -> run(operation),
                "/net/emustudio/application/gui/icons/inspection/" + icon + ".png", tooltip);
    }

    private void run(Operation operation) {
        if (closed) return;
        try { operation.run(); } catch (Exception failure) { logFailure(LOGGER, failure); }
    }

    void updateState() {
        boolean open = !closed;
        for (JComponent component : List.of(filter, add, openAnnotations, saveAnnotations))
            component.setEnabled(open);
        boolean selected = open && list.getSelectedValue() != null;
        edit.setEnabled(selected);
        delete.setEnabled(selected);
        if (!open) results.setVisible(false);
    }

    void hideResults() {
        results.setVisible(false);
    }

    void close() {
        closed = true;
        updateState();
        results.setVisible(false);
        filter.setComponentPopupMenu(null);
    }

    /** Re-reads user annotations, keeping the previewed row. */
    void refresh() {
        List<MemoryAnnotations.Entry> all = AnnotationEditor.userAnnotations(session.annotationEngine.all());
        MemoryAnnotations.Entry previewed = list.getSelectedValue();
        String needle = filter.getText().toLowerCase(Locale.ROOT);
        List<MemoryAnnotations.Entry> entries = all.stream()
                .filter(entry -> entry.text.toLowerCase(Locale.ROOT).contains(needle))
                .collect(Collectors.toList());
        EmuStudioGui.updateRows(rows, entries);
        if (previewed != null) list.setSelectedIndex(EmuStudioGui.rowOf(rows, entry -> entry.entryId == previewed.entryId));
        updateState();
        empty.setText(all.isEmpty()
                ? "<html>No annotations yet.<br>Select an address and create an annotation.</html>"
                : "<html>No matching annotations.<br>Change Search annotations.</html>");
        ((CardLayout) resultCards.getLayout()).show(resultCards, entries.isEmpty() ? "empty" : "list");
    }

    private void showResults() {
        results.show(filter, 0, filter.getHeight());
    }

    private void bindSearchKey(JComponent component, String key, Operation operation) {
        EmuStudioGui.bindKey(component, KeyStroke.getKeyStroke(key), "annotationSearch" + key, () -> run(operation));
    }

    private void move(int direction) {
        if (filter.isShowing() && !results.isVisible()) showResults();
        if (rows.isEmpty()) return;
        int selected = list.getSelectedIndex();
        int next = selected < 0 ? (direction > 0 ? 0 : rows.size() - 1)
                : Math.max(0, Math.min(rows.size() - 1, selected + direction));
        list.setSelectedIndex(next);
        list.ensureIndexIsVisible(next);
    }

    private void activate() {
        if (list.getSelectedIndex() < 0 && !rows.isEmpty()) list.setSelectedIndex(0);
        MemoryAnnotations.Entry entry = list.getSelectedValue();
        if (entry == null) return;
        editor.loadEntry(AnnotationEditor.editable(entry));
        results.setVisible(false);
        showAnnotation.accept(entry);
    }

    private boolean confirm(String message, String title) {
        return JOptionPane.showConfirmDialog(filter, message, title, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private Path choose(boolean save) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(save ? "Save annotations" : "Open annotations");
        int result = save ? chooser.showSaveDialog(filter) : chooser.showOpenDialog(filter);
        return result == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
    }

    /**
     * Keeps list navigation while giving annotation ranges and descriptions stable, scannable columns.
     */
    private static final class AnnotationRenderer extends JPanel implements ListCellRenderer<MemoryAnnotations.Entry> {
        private final DefaultListCellRenderer standard = new DefaultListCellRenderer();
        private final JLabel location = new JLabel(), title = new JLabel(), detail = new JLabel();

        AnnotationRenderer() {
            super(new BorderLayout(10, 0));
            location.setPreferredSize(new Dimension(122, 20));
            location.setVerticalAlignment(SwingConstants.TOP);
            for (JLabel label : List.of(location, title, detail)) label.putClientProperty("html.disable", true);
            JPanel text = new JPanel(new BorderLayout(0, 2));
            text.setOpaque(false);
            text.add(title, BorderLayout.NORTH);
            text.add(detail, BorderLayout.SOUTH);
            add(location, BorderLayout.WEST);
            add(text);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends MemoryAnnotations.Entry> list,
                                                      MemoryAnnotations.Entry entry,
                                                      int index, boolean selected, boolean focus) {
            standard.getListCellRendererComponent(list, entry, index, selected, focus);
            setBackground(standard.getBackground());
            setEnabled(list.isEnabled());
            setBorder(BorderFactory.createCompoundBorder(standard.getBorder(), BorderFactory.createEmptyBorder(3, 4, 3, 4)));
            for (JLabel label : List.of(location, title, detail)) {
                label.setForeground(standard.getForeground());
                label.setFont(list.getFont());
                label.setEnabled(list.isEnabled());
            }
            location.setFont(EmuStudioGui.monospaced(list));
            location.setText(addressRange(entry.start, entry.end));
            title.setText(entry.text.isBlank() ? "Unnamed annotation" : entry.text);
            detail.setText(entry.kind.equals("CODE") ? "Code" : "Data");
            setToolTipText(String.format("%04X %s", entry.start, entry.text));
            getAccessibleContext().setAccessibleName(location.getText() + ", " + title.getText() + ", " + detail.getText());
            return this;
        }
    }
}
