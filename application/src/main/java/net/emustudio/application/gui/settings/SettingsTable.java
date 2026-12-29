/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginSetting;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Edits settings of a plugin in a table. Lists are edited in the settings dialog.
 * <p>
 * Values are written immediately. A setting without a value shows its default one.
 */
public final class SettingsTable extends JPanel {
    private static final int VALUE = 1;
    private static final int MIN_ROWS = 2;
    private static final int MAX_ROWS = 7;

    private final Model model = new Model();
    private final JTable table = new JTable(model) {
        @Override
        public TableCellEditor getCellEditor(int row, int column) {
            return new ValueEditor(model.settings.get(row));
        }

        @Override
        public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
            Component cell = super.prepareRenderer(renderer, row, column);
            if (cell instanceof JLabel) {
                PluginSetting setting = model.settings.get(row);
                boolean isValue = convertColumnIndexToModel(column) == VALUE;
                String text = isValue
                        ? SettingValues.format(setting, getValueAt(row, column)) : setting.getLabel();
                ((JLabel) cell).setText(text);
                ((JLabel) cell).setToolTipText(isValue ? text : setting.getDescription().orElse(text));
            }
            return cell;
        }
    };
    private final JScrollPane scroll = new JScrollPane(table);
    private final JButton remove = new JButton("Remove");
    private final JButton edit = new JButton("Edit\u2026");
    private final JLabel error = new JLabel();
    private final Runnable openDialog;

    /**
     * @param openDialog opens the settings dialog of the shown plugin
     */
    public SettingsTable(Runnable openDialog) {
        super(new BorderLayout(0, 5));
        this.openDialog = Objects.requireNonNull(openDialog);

        table.getAccessibleContext().setAccessibleName("Plugin settings");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setShowGrid(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && !model.isCellEditable(row, VALUE)) {
                    openDialog();
                }
            }
        });
        remove.setToolTipText("Remove the value of the selected setting");
        remove.addActionListener(e -> removeSelected());
        edit.setToolTipText("Edit all settings of the plugin");
        edit.addActionListener(e -> openDialog());
        error.setForeground(UIManager.getColor("Component.error.focusedBorderColor"));
        error.setVisible(false);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(0, -6, 0, 0));
        buttons.add(remove);
        buttons.add(edit);
        JPanel controls = new JPanel(new BorderLayout(0, 3));
        controls.add(error, BorderLayout.NORTH);
        controls.add(buttons, BorderLayout.CENTER);
        add(scroll, BorderLayout.CENTER);
        add(controls, BorderLayout.SOUTH);
        showSettings(null, null);
    }

    /**
     * Shows settings of a plugin. Unfinished editing is cancelled.
     *
     * @param descriptor descriptor which declares the settings; null if it is not known
     * @param values     values of the settings; null if the descriptor is null
     */
    public void showSettings(PluginDescriptor descriptor, PluginSettingsImpl values) {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        error.setVisible(false);
        model.settings = (descriptor == null) ? List.of() : descriptor.getSettings();
        model.values = values;
        model.fireTableDataChanged();

        scroll.setVisible(model.getRowCount() > 0);
        remove.setVisible(model.getRowCount() > 0);
        int rows = Math.max(MIN_ROWS, Math.min(MAX_ROWS, model.getRowCount()));
        int height = table.getTableHeader().getPreferredSize().height + table.getRowHeight() * rows;
        Insets insets = scroll.getInsets();
        scroll.setPreferredSize(new Dimension(275, height + insets.top + insets.bottom));
        updateButtons();
        revalidate();
    }

    /**
     * Writes the edited value.
     *
     * @return false if the value is invalid; the reason is shown
     */
    public boolean stopEditing() {
        return !table.isEditing() || table.getCellEditor().stopCellEditing();
    }

    JTable getTable() {
        return table;
    }

    Optional<String> getError() {
        return error.isVisible() ? Optional.of(error.getText()) : Optional.empty();
    }

    private void openDialog() {
        if (stopEditing()) {
            openDialog.run();
            model.fireTableDataChanged();
        }
    }

    private void removeSelected() {
        int row = table.getSelectedRow();
        if (stopEditing()) {
            model.values.remove(model.settings.get(row).getName());
            model.fireTableRowsUpdated(row, row);
            updateButtons();
        }
    }

    private void updateButtons() {
        int row = table.getSelectedRow();
        remove.setEnabled(row >= 0 && row < model.getRowCount() && SettingValues.stored(model.values, model.settings.get(row)).isPresent());
        edit.setEnabled(model.values != null);
    }

    private void showError(String message) {
        error.setText(message);
        error.setToolTipText(message);
        error.setVisible(message != null);
    }

    private final class Model extends AbstractTableModel {
        private List<PluginSetting> settings = List.of();
        private PluginSettingsImpl values;

        @Override
        public int getRowCount() {
            return settings.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == VALUE ? "Value" : "Setting";
        }

        @Override
        public Object getValueAt(int row, int column) {
            PluginSetting setting = settings.get(row);
            if (column != VALUE) {
                return setting.getLabel();
            }
            return SettingValues.stored(values, setting).or(setting::getDefault).orElse(null);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            PluginSetting.Type type = settings.get(row).getType();
            return column == VALUE && type != PluginSetting.Type.LIST && type != PluginSetting.Type.KEY;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (Objects.equals(value, getValueAt(row, column))) {
                return;
            }
            if (value == null) {
                values.remove(settings.get(row).getName());
            } else {
                values.set(settings.get(row).getName(), value);
            }
            fireTableCellUpdated(row, column);
            updateButtons();
        }
    }

    private final class ValueEditor extends AbstractCellEditor implements TableCellEditor {
        private final PluginSetting setting;
        private JComponent field;
        private Object value;

        private ValueEditor(PluginSetting setting) {
            this.setting = setting;
        }

        @Override
        public Object getCellEditorValue() {
            return value;
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            this.value = value;
            List<?> choices = setting.getChoices();
            if (choices.isEmpty() && setting.getType() == PluginSetting.Type.BOOLEAN) {
                choices = List.of(false, true);
            }
            if (choices.isEmpty()) {
                JTextField text = new JTextField(SettingValues.format(setting, value));
                text.addActionListener(e -> stopCellEditing());
                field = text;
            } else {
                JComboBox<Object> combo = new JComboBox<>(choices.toArray());
                combo.setRenderer(new DefaultListCellRenderer() {
                    @Override
                    public Component getListCellRendererComponent(JList<?> list, Object item, int index,
                                                                  boolean selected, boolean focused) {
                        return super.getListCellRendererComponent(
                                list, SettingValues.format(setting, item), index, selected, focused
                        );
                    }
                });
                combo.setSelectedItem(value);
                combo.addActionListener(e -> stopCellEditing());
                field = combo;
            }
            return field;
        }

        @Override
        public boolean stopCellEditing() {
            try {
                value = readValue();
            } catch (IllegalArgumentException e) {
                showError(e.getMessage());
                return false;
            }
            showError(null);
            return super.stopCellEditing();
        }

        @Override
        public void cancelCellEditing() {
            showError(null);
            super.cancelCellEditing();
        }

        private Object readValue() {
            if (field instanceof JComboBox) {
                return ((JComboBox<?>) field).getSelectedItem();
            }
            String text = ((JTextField) field).getText();
            if (text.equals(SettingValues.format(setting, value))) {
                return value;
            }
            if (text.isBlank() && setting.getType() != PluginSetting.Type.STRING) {
                return null;
            }
            return SettingValues.check(setting, SettingValues.parse(setting.getType(), text));
        }
    }
}
