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
import net.emustudio.application.gui.schema.WiringCheck;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Sets the context IDs at the ends of a connection.
 * <p>
 * Each end offers the IDs which its plugin declares in "provides" and "requires". Any other valid ID can be typed.
 */
public class ConnectionDialog extends JDialog {
    private static final Color ERROR_COLOR = new Color(0xb00020);
    private static final String ID_RULE = "Enter up to 32 lowercase letters, digits or hyphens, starting with a letter.";

    private final ConnectionLine line;
    private final Runnable onChange;
    private final JComboBox<String> cmbFrom;
    private final JComboBox<String> cmbTo;
    private final JLabel lblError = new JLabel(" ");

    /**
     * @param parent   parent window
     * @param line     connection line
     * @param from     descriptor of the plugin at the "from" end, if known
     * @param to       descriptor of the plugin at the "to" end, if known
     * @param onChange called after the IDs are changed
     */
    public ConnectionDialog(Window parent, ConnectionLine line, Optional<PluginDescriptor> from,
                            Optional<PluginDescriptor> to, Runnable onChange) {
        super(parent, "Connection", ModalityType.APPLICATION_MODAL);
        this.line = Objects.requireNonNull(line);
        this.onChange = Objects.requireNonNull(onChange);

        Map<String, String> fromIds = declaredIds(from);
        Map<String, String> toIds = declaredIds(to);
        cmbFrom = createCombo(fromIds, line.getFromPort());
        cmbTo = createCombo(toIds, line.getToPort());

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        pack();
        setMinimumSize(new Dimension(Math.max(getWidth(), 420), getHeight()));
        setLocationRelativeTo(parent);
    }

    private JPanel createContent() {
        Element from = line.getFrom();
        Element to = line.getTo();
        String arrow = line.isBidirectional() ? "\u2194" : "\u2192";

        JLabel lblTitle = new JLabel(from.getPluginName() + "  " + arrow + "  " + to.getPluginName());
        lblTitle.setFont(lblTitle.getFont().deriveFont(Font.BOLD));

        JLabel lblHint = new JLabel(
                "<html><body style='width: 300px'>Each end has the ID of a context. Keep <i>default</i> unless a "
                        + "plugin needs to tell its connections apart.</body></html>"
        );
        lblHint.setForeground(Constants.HINT_COLOR);
        lblError.setForeground(ERROR_COLOR);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 0, 4, 8);
        c.anchor = GridBagConstraints.LINE_START;
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        form.add(lblTitle, c);
        c.gridy++;
        form.add(lblHint, c);
        addRow(form, c, "ID at " + from.getPluginName() + ":", cmbFrom);
        addRow(form, c, "ID at " + to.getPluginName() + ":", cmbTo);
        c.gridx = 0;
        c.gridy++;
        c.gridwidth = 2;
        form.add(lblError, c);

        JButton btnOk = new JButton("OK");
        JButton btnCancel = new JButton("Cancel");
        btnOk.addActionListener(e -> apply());
        btnCancel.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(btnOk);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
        buttons.add(btnOk);
        buttons.add(btnCancel);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        return content;
    }

    private static void addRow(JPanel form, GridBagConstraints c, String label, JComboBox<String> combo) {
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        JLabel lbl = new JLabel(label);
        lbl.setLabelFor(combo);
        form.add(lbl, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(combo, c);
    }

    private void apply() {
        String fromPort = selectedId(cmbFrom);
        String toPort = selectedId(cmbTo);
        if (!PluginConnection.isValidId(fromPort) || !PluginConnection.isValidId(toPort)) {
            lblError.setText(ID_RULE);
            return;
        }
        line.setPorts(fromPort, toPort);
        onChange.run();
        dispose();
    }

    private static String selectedId(JComboBox<String> combo) {
        Object item = combo.getEditor().getItem();
        return (item == null) ? "" : item.toString().trim();
    }

    /**
     * @return valid IDs declared by a plugin, with their descriptions; the default ID first
     */
    private static Map<String, String> declaredIds(Optional<PluginDescriptor> descriptor) {
        Map<String, String> ids = new LinkedHashMap<>();
        ids.put(ContextDescriptor.DEFAULT_ID, "");
        descriptor.ifPresent(d -> {
            describe(ids, d.getRequires(), "requires");
            describe(ids, d.getProvides(), "provides");
        });
        ids.computeIfPresent(ContextDescriptor.DEFAULT_ID, (id, text) -> text.isEmpty() ? "used when no ID is set" : text);
        return ids;
    }

    private static void describe(Map<String, String> ids, List<ContextDescriptor> contexts, String role) {
        Map<String, String> byId = contexts.stream()
                .filter(context -> PluginConnection.isValidId(context.getId()))
                .collect(Collectors.groupingBy(
                        ContextDescriptor::getId, LinkedHashMap::new,
                        Collectors.mapping(WiringCheck::label, Collectors.joining(", "))
                ));
        byId.forEach((id, labels) -> ids.merge(id, role + " " + labels, (a, b) -> a.isEmpty() ? b : a + "; " + b));
    }

    private static JComboBox<String> createCombo(Map<String, String> ids, String selected) {
        JComboBox<String> combo = new JComboBox<>(ids.keySet().toArray(new String[0]));
        combo.setEditable(true);
        combo.setSelectedItem(selected);
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                String id = String.valueOf(value);
                String description = ids.getOrDefault(id, "");
                Object text = (index < 0 || description.isEmpty())
                        ? id
                        : "<html>" + escape(id) + " &nbsp;<font color='gray'>" + escape(description) + "</font></html>";
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        return combo;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
