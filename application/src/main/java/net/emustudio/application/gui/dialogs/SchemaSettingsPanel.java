/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.PluginSetting;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

final class SchemaSettingsPanel extends JPanel {
    private static final String VALUE = "value";
    private final Rows rows = new Rows();
    private final JButton add = new JButton("Add setting…");
    private final JButton edit = new JButton("Edit TOML…");
    private final JButton browse;
    private final Dialogs dialogs;
    private final JLabel validation = new JLabel();
    private final JTable table = new JTable(rows) {
        @Override
        public TableCellEditor getCellEditor(int row, int column) {
            return new ScalarEditor(rows.definition(row));
        }

        @Override
        public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
            Component cell = super.prepareRenderer(renderer, row, column);
            if (cell instanceof JComponent) {
                String key = rows.keys.get(row);
                ((JComponent) cell).setToolTipText(rows.definition(row) == null
                        ? key + " · Undeclared, read-only" : key);
            }
            return cell;
        }
    };
    private final JScrollPane tableScroll = new JScrollPane(table);

    SchemaSettingsPanel(EmuStudioGui gui, Dialogs dialogs) {
        super(new BorderLayout(0, 5));
        this.dialogs = Objects.requireNonNull(dialogs);
        this.browse = gui.button("Browse…");
        gui.styleTable(table);
        table.setName("schemaSettings");
        table.getAccessibleContext().setAccessibleName("Plugin instance settings");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && table.columnAtPoint(event.getPoint()) == 1) {
                    editSelectedCompound();
                }
            }
        });
        table.getSelectionModel().addListSelectionListener(event -> updateButtons());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        actions.add(add);
        actions.add(Box.createHorizontalStrut(6));
        actions.add(edit);
        actions.add(Box.createHorizontalStrut(6));
        actions.add(browse);
        add.setName("schemaAddSetting");
        add.addActionListener(event -> addSetting());
        edit.addActionListener(event -> editSelectedCompound());
        browse.setName("schemaBrowseFile");
        browse.addActionListener(event -> chooseFile());
        Color errorColor = UIManager.getColor("Component.error.focusedBorderColor");
        validation.setForeground(errorColor == null ? new Color(173, 64, 51) : errorColor);
        validation.setVisible(false);

        JPanel controls = new JPanel(new BorderLayout(0, 3));
        controls.add(actions, BorderLayout.NORTH);
        controls.add(validation, BorderLayout.SOUTH);
        add(tableScroll, BorderLayout.CENTER);
        add(controls, BorderLayout.SOUTH);
        updateButtons();
    }

    void showSettings(Config settings, Map<String, PluginSetting> definitions) {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        rows.settings = settings;
        rows.definitions = definitions;
        validation.setVisible(false);
        reloadRows();
    }

    boolean commitEditing() {
        return !table.isEditing() || table.getCellEditor().stopCellEditing();
    }

    private void reloadRows() {
        rows.keys.clear();
        rows.keys.addAll(rows.settings.valueMap().keySet());
        rows.keys.sort(Comparator.comparing((String key) -> !rows.definitions.containsKey(key))
                .thenComparing(key -> rows.definition(key) == null ? key : rows.definition(key).label(),
                        String.CASE_INSENSITIVE_ORDER));
        rows.fireTableDataChanged();
        int height = table.getTableHeader().getPreferredSize().height
                + table.getRowHeight() * Math.max(2, Math.min(7, rows.getRowCount()));
        tableScroll.setPreferredSize(new Dimension(275, height + 4));
        updateButtons();
        revalidate();
    }

    private List<Choice> missingSettings() {
        List<Choice> result = new ArrayList<>();
        rows.definitions.forEach((key, definition) -> {
            if (!rows.settings.contains(List.of(key))) {
                result.add(new Choice(key, definition));
            }
        });
        result.sort(Comparator.comparing(choice -> choice.name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private void updateButtons() {
        int row = table.getSelectedRow();
        add.setEnabled(!missingSettings().isEmpty());
        edit.setEnabled(row >= 0 && row < rows.getRowCount() && isCompound(rows.definition(row)));
        browse.setVisible(rows.keys.stream().anyMatch(this::isFileSetting));
        browse.setEnabled(row >= 0 && row < rows.getRowCount() && isFileSetting(rows.keys.get(row)));
    }

    private boolean isFileSetting(String key) {
        PluginSetting definition = rows.definition(key);
        return key.endsWith("FileName") && definition != null && definition.type() == PluginSetting.Type.STRING
                && definition.choices().isEmpty();
    }

    private void chooseFile() {
        int row = table.getSelectedRow();
        if (row < 0 || !isFileSetting(rows.keys.get(row)) || !commitEditing()) {
            return;
        }
        Path directory = null;
        Object value = rows.getValueAt(row, 1);
        if (value instanceof String && !((String) value).isBlank()) {
            try {
                directory = Path.of((String) value).toAbsolutePath().getParent();
            } catch (InvalidPathException ignored) {
                // Let the user replace the invalid path using the default directory.
            }
        }
        dialogs.chooseFile(rows.definition(row).label(), "Select", directory, false, List.of())
                .ifPresent(file -> rows.setValueAt(file.toString(), row, 1));
    }

    private void addSetting() {
        if (!commitEditing()) {
            return;
        }
        List<Choice> choices = missingSettings();
        if (choices.isEmpty()) {
            return;
        }
        Choice choice = (Choice) JOptionPane.showInputDialog(this, "Choose a declared setting to add.",
                "Add setting", JOptionPane.PLAIN_MESSAGE, null, choices.toArray(), choices.get(0));
        if (choice == null) {
            return;
        }
        PluginSetting definition = rows.definitions.get(choice.key);
        Object value = definition.defaultValue();
        if (value == null) {
            value = isCompound(definition) ? promptToml(choice.name, definition, null)
                    : promptScalar(choice.name, definition);
        }
        if (value != null) {
            rows.settings.set(List.of(choice.key), value);
            reloadRows();
            int row = rows.keys.indexOf(choice.key);
            table.getSelectionModel().setSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 1, true));
        }
    }

    private void editSelectedCompound() {
        int row = table.getSelectedRow();
        if (row < 0 || !isCompound(rows.definition(row)) || !commitEditing()) {
            return;
        }
        String key = rows.keys.get(row);
        PluginSetting definition = rows.definition(row);
        Object value = promptToml(definition.label(), definition, rows.settings.get(List.of(key)));
        if (value != null) {
            rows.settings.set(List.of(key), value);
            rows.fireTableRowsUpdated(row, row);
        }
    }

    private Object promptToml(String label, PluginSetting definition, Object previous) {
        String initialText = previous == null ? (definition.type() == PluginSetting.Type.LIST ? "value = []" : "[value]")
                : toToml(previous);
        JTextArea input = new JTextArea(initialText, 12, 45);
        input.setName("schemaTomlValue");
        input.setFont(new Font(Font.MONOSPACED, Font.PLAIN, input.getFont().getSize()));
        return promptValue(label, "Edit the TOML value. Existing undeclared keys are read-only.",
                new JScrollPane(input), () -> definition.edit(readToml(input.getText()), previous));
    }

    private Object promptScalar(String label, PluginSetting definition) {
        JComponent input = scalarInput(definition, null);
        return promptValue(label, "Enter " + label + ".", input,
                () -> definition.edit(fromInput(input, definition), null));
    }

    private Object promptValue(String label, String message, JComponent editor, Supplier<Object> edit) {
        JLabel feedback = new JLabel(message);
        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.add(feedback, BorderLayout.NORTH);
        content.add(editor, BorderLayout.CENTER);
        while (JOptionPane.showConfirmDialog(this, content, label, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                return edit.get();
            } catch (RuntimeException invalid) {
                feedback.setText(invalid.getMessage());
            }
        }
        return null;
    }

    static Object readToml(String text) {
        Config config = new TomlParser().parse(text);
        if (config.valueMap().size() != 1 || !config.contains(VALUE)) {
            throw new IllegalArgumentException("Enter one TOML value under the key 'value'.");
        }
        return config.get(VALUE);
    }

    static String toToml(Object value) {
        Config document = Config.inMemory();
        document.set(VALUE, value);
        return new TomlWriter().writeToString(document);
    }

    private static boolean isCompound(PluginSetting definition) {
        return definition != null && (definition.type() == PluginSetting.Type.TABLE
                || definition.type() == PluginSetting.Type.LIST);
    }

    private static JComponent scalarInput(PluginSetting definition, Object value) {
        List<?> choices = definition.choices();
        if (definition.type() == PluginSetting.Type.BOOLEAN && choices.isEmpty()) {
            choices = List.of(false, true);
        }
        if (!choices.isEmpty()) {
            List<Object> options = new ArrayList<>(choices);
            if (value != null && !options.contains(value)) {
                options.add(0, value);
            }
            JComboBox<?> combo = new JComboBox<>(options.toArray());
            if (value != null) {
                combo.setSelectedItem(value);
            }
            return combo;
        }
        return new JTextField(value == null ? "" : value.toString(), 20);
    }

    private static Object fromInput(JComponent field, PluginSetting definition) {
        if (field instanceof JComboBox<?>) {
            return ((JComboBox<?>) field).getSelectedItem();
        }
        String text = ((JTextField) field).getText();
        return definition.type() == PluginSetting.Type.STRING ? text : readToml(VALUE + " = " + text);
    }

    private final class Rows extends AbstractTableModel {
        private Config settings = Config.inMemory();
        private Map<String, PluginSetting> definitions = Map.of();
        private final List<String> keys = new ArrayList<>();

        PluginSetting definition(String key) {
            return definitions.get(key);
        }

        PluginSetting definition(int row) {
            return definition(keys.get(row));
        }

        @Override
        public int getRowCount() {
            return keys.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Setting" : "Value";
        }

        @Override
        public Object getValueAt(int row, int column) {
            String key = keys.get(row);
            PluginSetting definition = definition(key);
            if (column == 0) {
                return definition == null ? key + " (read-only)" : definition.label();
            }
            return settings.get(List.of(key));
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            if (column != 1 || row < 0 || row >= keys.size()) {
                return false;
            }
            PluginSetting definition = definition(row);
            return definition != null && !isCompound(definition);
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (isCellEditable(row, column)) {
                String key = keys.get(row);
                Object original = settings.get(List.of(key));
                if (!Objects.equals(value, original)) {
                    settings.set(List.of(key), definition(row).edit(value, original));
                    fireTableCellUpdated(row, column);
                }
            }
        }
    }

    private final class ScalarEditor extends AbstractCellEditor implements TableCellEditor {
        private final PluginSetting definition;
        private JComponent field;
        private Object original;
        private Object value;

        ScalarEditor(PluginSetting definition) {
            this.definition = definition;
        }

        @Override
        public Object getCellEditorValue() {
            return value;
        }

        @Override
        public Component getTableCellEditorComponent(JTable editorTable, Object original, boolean selected,
                                                     int row, int column) {
            this.original = original;
            field = scalarInput(definition, original);
            if (field instanceof JComboBox<?>) {
                ((JComboBox<?>) field).addActionListener(event -> stopCellEditing());
            } else {
                ((JTextField) field).addActionListener(event -> stopCellEditing());
            }
            return field;
        }

        @Override
        public boolean stopCellEditing() {
            try {
                boolean unchangedText = field instanceof JTextField && original != null
                        && ((JTextField) field).getText().equals(original.toString());
                Object edited = unchangedText ? original : fromInput(field, definition);
                value = Objects.equals(edited, original) ? original : definition.edit(edited, original);
                validation.setVisible(false);
                return super.stopCellEditing();
            } catch (RuntimeException invalid) {
                validation.setText(invalid.getMessage());
                validation.setVisible(true);
                return false;
            }
        }

        @Override
        public void cancelCellEditing() {
            validation.setVisible(false);
            super.cancelCellEditing();
        }
    }

    private static final class Choice {
        private final String key;
        private final String name;

        Choice(String key, PluginSetting definition) {
            this.key = key;
            this.name = definition.label() + " (" + key + ")";
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
