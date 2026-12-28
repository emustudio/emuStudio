/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.annotations.AnnotationFile;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toolbar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;

/**
 * Finds comments in the memory, and changes annotations of the user at the address selected in the debugger table.
 */
public final class AnnotationBar extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnnotationBar.class);
    private static final List<FileType> FILE_TYPES = List.of(
            new FileType("emuStudio annotations", AnnotationFile.EXTENSION)
    );
    private static final String LIST = "list";
    private static final String EMPTY = "empty";

    private final DebugTable table;
    private final DebugTableModel model;
    private final AnnotationStore annotations;
    private final AnnotationEditor editor;
    private final Dialogs dialogs;
    private final IntSupplier currentLocation;
    private final int addressSpaceSize;

    private final JTextField search = new JTextField(14);
    private final JPopupMenu popup = new JPopupMenu();
    private final CardLayout cards = new CardLayout();
    private final JPanel results = new JPanel(cards);
    private final DefaultListModel<Annotation> found = new DefaultListModel<>();
    private final JList<Annotation> list = new JList<>(found);
    private final JLabel empty = new JLabel("", SwingConstants.CENTER);

    private Button edit;
    private Button remove;
    private Button save;
    private Path directory = Path.of(System.getProperty("user.home"));

    /**
     * @param currentLocation address of the current instruction
     */
    public AnnotationBar(DebugTable table, DebugTableModel model, AnnotationStore annotations, AnnotationEditor editor,
                         GUI gui, Dialogs dialogs, IntSupplier currentLocation, int addressSpaceSize) {
        super(new BorderLayout(UIScale.scale(6), 0));
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
        this.annotations = Objects.requireNonNull(annotations);
        this.editor = Objects.requireNonNull(editor);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.currentLocation = Objects.requireNonNull(currentLocation);
        this.addressSpaceSize = addressSpaceSize;

        initSearch();
        initPopup();
        Panel buttons = gui.panel();
        buildButtons(buttons.toolbar());

        JPanel middle = new JPanel(new GridBagLayout()); // keeps the height of the field
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        middle.add(search, constraints);
        add(middle, BorderLayout.CENTER);
        add(SwingContent.component(buttons), BorderLayout.LINE_END);

        table.addPropertyChangeListener(DebugTable.SELECTED_LOCATION, e -> updateButtons());
        annotations.addListener(new AnnotationRefresh(this::refresh));
        refresh();
    }

    private void buildButtons(Toolbar toolbar) {
        button(toolbar, "Annotate the selected address", "add.svg", () -> {
            int selected = table.getSelectedLocation();
            editor.add(selected >= 0 ? selected : currentLocation.getAsInt());
        });
        edit = button(toolbar, "Edit the selected annotation", "rename.svg",
                () -> getSelected().ifPresent(editor::edit));
        remove = button(toolbar, "Remove the selected annotation", "delete.svg",
                () -> getSelected().ifPresent(annotations::remove));
        toolbar.separator();
        button(toolbar, "Open annotations", "open-file.svg", this::open);
        save = button(toolbar, "Save annotations", "save.svg", this::save);
    }

    private static Button button(Toolbar toolbar, String text, String icon, Runnable action) {
        return toolbar.button(text, action).icon(GuiUtils.icon(icon));
    }

    /**
     * @return annotation of the user at the selected address: the one which he found there, or the shortest one
     */
    private Optional<Annotation> getSelected() {
        int location = table.getSelectedLocation();
        Annotation shown = list.getSelectedValue();
        if (shown != null && shown.getStart() == location && AnnotationOwners.isUser(shown)) {
            return Optional.of(shown);
        }
        return annotations.getUserComments(location).stream().findFirst();
    }

    private void initSearch() {
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search annotations");
        search.putClientProperty(
                FlatClientProperties.TEXT_FIELD_LEADING_ICON, SwingIcons.load(GuiUtils.icon("find.svg"), 16)
        );
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        search.getAccessibleContext().setAccessibleName("Search annotations");
        search.setMinimumSize(new Dimension(UIScale.scale(100), search.getPreferredSize().height));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                find();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                find();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                find();
            }

            private void find() {
                refresh();
                if (search.hasFocus()) {
                    showResults();
                }
            }
        });
        search.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    showResults();
                }
            }
        });
        search.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                popup.setVisible(false);
            }
        });
        search.addActionListener(e -> showFound());
        bind("DOWN", () -> move(1));
        bind("UP", () -> move(-1));
        bind("ESCAPE", () -> popup.setVisible(false));
    }

    private void bind(String key, Runnable action) {
        search.getInputMap().put(KeyStroke.getKeyStroke(key), "annotations" + key);
        search.getActionMap().put("annotations" + key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void initPopup() {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false); // the user continues to write
        list.getAccessibleContext().setAccessibleName("Annotations");
        list.setCellRenderer(new AnnotationRenderer());
        list.setFixedCellHeight(UIScale.scale(24));
        list.setFixedCellWidth(UIScale.scale(280));
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = list.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && row >= 0
                        && list.getCellBounds(row, row).contains(e.getPoint())) {
                    showFound();
                }
            }
        });
        empty.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(null);
        results.add(scroll, LIST);
        results.add(empty, EMPTY);
        popup.setFocusable(false);
        popup.setLayout(new BorderLayout());
        popup.add(results);
    }

    private void showResults() {
        if (!popup.isVisible() && search.isShowing()) {
            int height = UIScale.scale(200);
            popup.setPopupSize(Math.max(UIScale.scale(320), search.getWidth()), height);
            popup.show(search, 0, -height); // the bar is at the bottom of the window
        }
    }

    private void move(int direction) {
        showResults();
        if (!found.isEmpty()) {
            int selected = list.getSelectedIndex();
            int next = (selected < 0 && direction < 0)
                    ? found.size() - 1 : Math.max(0, Math.min(found.size() - 1, selected + direction));
            list.setSelectedIndex(next);
            list.ensureIndexIsVisible(next);
        }
    }

    private void showFound() {
        Annotation annotation = list.getSelectedValue();
        if (annotation == null && !found.isEmpty()) {
            annotation = found.get(0);
        }
        if (annotation != null) {
            popup.setVisible(false);
            table.selectLocation(annotation.getStart());
            model.showLocation(annotation.getStart());
        }
    }

    private void refresh() {
        List<Annotation> all = annotations.getAll(Annotations.Kind.COMMENT);
        String text = search.getText().strip().toLowerCase(Locale.ROOT);
        Annotation selected = list.getSelectedValue();
        found.clear();
        found.addAll(all.stream()
                .filter(annotation -> describe(annotation).toLowerCase(Locale.ROOT).contains(text))
                .collect(Collectors.toList()));
        list.setSelectedValue(selected, true);
        empty.setText(all.isEmpty()
                ? "<html><center>No annotations yet.<br>Select an address and create an annotation.</center></html>"
                : "No matching annotations.");
        cards.show(results, found.isEmpty() ? EMPTY : LIST);
        updateButtons();
        save.enabled(all.stream().anyMatch(AnnotationOwners::isUser));
    }

    private void updateButtons() {
        boolean mine = getSelected().isPresent();
        edit.enabled(mine);
        remove.enabled(mine);
    }

    private String describe(Annotation annotation) {
        return model.formatAddress(annotation.getStart()) + "  " + annotation.getText();
    }

    private void open() {
        dialogs.openFile("Open annotations", directory, FILE_TYPES).ifPresent(path -> {
            directory = path.getParent();
            background("Open annotations", () -> AnnotationFile.load(path, annotations, addressSpaceSize), skipped -> {
                if (skipped > 0) {
                    dialogs.showInfo("Skipped annotations which are not valid: " + skipped, "Open annotations");
                }
            });
        });
    }

    private void save() {
        dialogs.saveFile("Save annotations", directory, FILE_TYPES).ifPresent(path -> {
            directory = path.getParent();
            background("Save annotations", () -> {
                AnnotationFile.save(path, annotations);
                return null;
            }, ignored -> {
            });
        });
    }

    private <T> void background(String title, Callable<T> task, Consumer<T> then) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override
            protected void done() {
                try {
                    then.accept(get());
                } catch (ExecutionException e) {
                    LOGGER.warn("{} failed", title, e.getCause());
                    dialogs.showError(title + " failed: " + e.getCause().getMessage(), title);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private final class AnnotationRenderer extends DefaultListCellRenderer {

        private AnnotationRenderer() {
            putClientProperty("html.disable", true);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                      boolean cellHasFocus) {
            return super.getListCellRendererComponent(
                    list, describe((Annotation) value), index, isSelected, cellHasFocus
            );
        }
    }
}
