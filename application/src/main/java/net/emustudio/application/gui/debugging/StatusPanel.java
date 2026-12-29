/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.Palette;
import net.emustudio.application.debugging.DebuggingImpl.StatusEntry;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.gui.GuiUtils;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Status of the CPU: the status entries of plugins, by groups.
 * <p>
 * Registers and other groups are grids of fields, in the order in which plugins added them. A group {@code Alternate X} is in
 * a tab beside the group {@code X}. Flags are a table, and the group {@code CPU} shows whether the CPU runs and how fast.
 */
public final class StatusPanel extends JPanel implements Scrollable {
    private static final String FLAGS = "Flags";
    private static final String CPU = "CPU";
    private static final String ALTERNATE = "alternate ";
    private static final String STATE = "state";
    private static final String FREQUENCY = "freq";
    private static final String UNKNOWN_FREQUENCY = "N/A";
    private static final String HEX_PREFIX = "0x";

    private static final int COLUMNS = 3;
    private static final int LONGEST_NARROW_LABEL = 4;
    private static final int FIELD_LENGTH = 5;

    private final List<Value> values = new ArrayList<>();
    private boolean running;

    /**
     * @param hasCpu          whether the computer has a CPU
     * @param entries         status entries, in order
     * @param targetFrequency component which shows or changes the frequency of the CPU; null if the CPU has none
     */
    public StatusPanel(boolean hasCpu, List<StatusEntry> entries, JComponent targetFrequency) {
        super(new GridBagLayout());
        Map<String, List<StatusEntry>> groups = new LinkedHashMap<>();
        entries.forEach(entry -> groups.computeIfAbsent(entry.getGroup(), g -> new ArrayList<>()).add(entry));
        List<StatusEntry> cpu = Objects.requireNonNullElse(groups.remove(CPU), List.of());

        if (groups.isEmpty() && cpu.isEmpty() && targetFrequency == null) {
            JLabel empty = new JLabel(
                    hasCpu ? "The CPU shows no values." : "The computer has no CPU.", SwingConstants.CENTER
            );
            empty.setEnabled(false);
            addRow(empty, 0);
        } else {
            addGroups(groups);
            addRow(createRunControl(cpu, targetFrequency), 8);
        }
        GridBagConstraints rest = new GridBagConstraints();
        rest.gridx = 0;
        rest.weighty = 1;
        add(Box.createGlue(), rest);
        refresh();
    }

    /**
     * @param running whether the CPU runs; then only its state and frequency have values
     */
    public void setRunning(boolean running) {
        this.running = running;
        refresh();
    }

    public void refresh() {
        values.forEach(value -> value.refresh(running));
    }

    /**
     * Refreshes only values which change while the CPU runs.
     */
    public void refreshLive() {
        values.stream().filter(value -> value.entry.getExpression().isLive()).forEach(value -> value.refresh(running));
    }

    private void addGroups(Map<String, List<StatusEntry>> groups) {
        List<AlignedLabel> aligned = new ArrayList<>();
        Map<String, String> alternates = new LinkedHashMap<>();
        for (String name : groups.keySet()) {
            groups.keySet().stream()
                    .filter(other -> other.toLowerCase(Locale.ROOT).equals(ALTERNATE + name.toLowerCase(Locale.ROOT)))
                    .findFirst().ifPresent(other -> alternates.put(name, other));
        }

        boolean first = true;
        for (Map.Entry<String, List<StatusEntry>> group : groups.entrySet()) {
            String name = group.getKey();
            if (alternates.containsValue(name)) {
                continue;
            }
            String alternate = alternates.get(name);
            if (alternate != null) {
                JTabbedPane tabs = new JTabbedPane();
                tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_HEIGHT, 26);
                tabs.addTab(name, padded(createGrid(group.getValue(), aligned)));
                tabs.addTab(alternate, padded(createGrid(groups.get(alternate), aligned)));
                addRow(tabs, first ? 0 : 8);
            } else {
                if (!first) {
                    addRow(new JLabel(name + ":"), 8);
                }
                addRow(name.equals(FLAGS)
                        ? createFlags(group.getValue()) : createGrid(group.getValue(), aligned), first ? 0 : 4);
            }
            first = false;
        }
    }

    private static JComponent padded(JComponent component) {
        component.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        return component;
    }

    private void addRow(JComponent component, int gap) {
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = UIScale.scale(new Insets(gap, 0, 0, 0));
        add(new Row(component), row);
    }

    private static boolean isNarrow(List<StatusEntry> entries) {
        return entries.stream().allMatch(entry -> entry.getLabel().length() <= LONGEST_NARROW_LABEL);
    }

    private JComponent createGrid(List<StatusEntry> entries, List<AlignedLabel> aligned) {
        boolean narrow = isNarrow(entries);
        int columns = (narrow && entries.size() != 2) ? COLUMNS : 2;
        JPanel grid = new JPanel(new GridBagLayout());
        GridBagConstraints cell = new GridBagConstraints();
        for (int i = 0; i < Math.max(entries.size(), columns); i++) {
            boolean empty = i >= entries.size();
            int column = i % columns;
            String text = empty ? "" : entries.get(i).getLabel();
            JLabel label = narrow ? new AlignedLabel(text, aligned) : createLabel(text);
            JTextField field = createField();
            if (empty) {
                field.setBorder(null);
                field.setFocusable(false);
                field.setOpaque(false);
            } else {
                label.setLabelFor(field);
                field.getAccessibleContext().setAccessibleName(entries.get(i).getLabel());
                values.add(new Value(entries.get(i), field, evaluation -> show(field, evaluation)));
            }

            cell.gridx = 2 * column;
            cell.gridy = i / columns;
            cell.weightx = 0;
            cell.fill = GridBagConstraints.NONE;
            cell.anchor = GridBagConstraints.LINE_START;
            cell.insets = UIScale.scale(new Insets(2, column == 0 ? 0 : 8, 2, 6));
            grid.add(label, cell);

            cell.gridx++;
            cell.weightx = 1;
            cell.fill = GridBagConstraints.HORIZONTAL;
            cell.insets = UIScale.scale(new Insets(2, 0, 2, 0));
            grid.add(field, cell);
        }
        return grid;
    }

    private static void show(JTextField field, Evaluation evaluation) {
        String text = evaluation.getText();
        String shown = text.startsWith(HEX_PREFIX) ? text.substring(HEX_PREFIX.length()) : text;
        if (!shown.equals(field.getText())) {
            field.setText(shown);
            field.setCaretPosition(0);
        }
        // A long value does not fit in
        field.setToolTipText(text.length() > FIELD_LENGTH + HEX_PREFIX.length() ? text : null);
    }

    private static JLabel createLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return label;
    }

    private static JTextField createField() {
        JTextField field = new JTextField(FIELD_LENGTH);
        field.setFont(GuiUtils.monospaced(Font.PLAIN, field.getFont().getSize()));
        field.setEditable(false);
        field.setBorder(new FieldBorder());
        return field;
    }

    private JComponent createFlags(List<StatusEntry> flags) {
        JPanel table = new JPanel(new GridLayout(2, 0));
        table.putClientProperty(FlatClientProperties.STYLE, "background: $Table.background");
        table.setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
        flags.forEach(flag -> table.add(new JLabel(flag.getLabel())));
        for (StatusEntry flag : flags) {
            JLabel value = new JLabel();
            value.getAccessibleContext().setAccessibleDescription(flag.getLabel());
            addText(flag, value, "");
            table.add(value);
        }
        for (Component label : table.getComponents()) {
            label.setPreferredSize(new Dimension(UIScale.scale(20), UIScale.scale(20)));
        }
        return table;
    }

    private JComponent createRunControl(List<StatusEntry> entries, JComponent targetFrequency) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Run control"), BorderFactory.createEmptyBorder(4, 8, 8, 8)
        ));
        entries.stream().filter(entry -> isExpression(entry, STATE)).findFirst().ifPresent(entry -> {
            JLabel state = new JLabel(" ") {
                @Override
                public Color getForeground() {
                    return Palette.current().runState;
                }
            };
            state.setFont(GuiUtils.monospaced(Font.BOLD, Math.round(state.getFont().getSize() * 1.5f)));
            addText(entry, state, " ");
            addWide(panel, state);
            addWide(panel, new JSeparator());
        });
        if (targetFrequency != null) {
            addProperty(panel, "CPU frequency:", targetFrequency);
        }
        for (StatusEntry entry : entries) {
            if (!isExpression(entry, STATE)) {
                boolean frequency = isExpression(entry, FREQUENCY);
                JLabel value = createLabel(" ");
                addText(entry, value, frequency ? UNKNOWN_FREQUENCY : " ");
                addProperty(panel, frequency ? "Runtime frequency:" : entry.getLabel() + ":", value);
            }
        }
        return panel;
    }

    private static boolean isExpression(StatusEntry entry, String source) {
        return entry.getExpression().getSource().strip().equalsIgnoreCase(source);
    }

    private static void addWide(JPanel panel, JComponent component) {
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.gridwidth = 2;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = UIScale.scale(new Insets(0, 0, 6, 0));
        panel.add(component, row);
    }

    private static void addProperty(JPanel panel, String title, JComponent value) {
        GridBagConstraints cell = new GridBagConstraints();
        cell.gridx = 0;
        cell.anchor = GridBagConstraints.LINE_START;
        cell.insets = UIScale.scale(new Insets(2, 0, 2, 8));
        JLabel label = new JLabel(title);
        label.setLabelFor(findInput(value));
        panel.add(label, cell);
        cell.gridx = 1;
        cell.weightx = 1;
        cell.fill = GridBagConstraints.HORIZONTAL;
        cell.insets = UIScale.scale(new Insets(2, 0, 2, 0));
        value.setMinimumSize(new Dimension(0, value.getPreferredSize().height));
        panel.add(value, cell);
    }

    private static Component findInput(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JTextField || component instanceof JComboBox) {
                return component;
            }
            Component input = (component instanceof Container) ? findInput((Container) component) : null;
            if (input != null) {
                return input;
            }
        }
        return null;
    }

    private void addText(StatusEntry entry, JLabel label, String blank) {
        label.putClientProperty("html.disable", true);
        values.add(new Value(entry, label, evaluation -> {
            String text = evaluation.getText();
            label.setText(text.isBlank() ? blank : text);
        }));
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
        return UIScale.scale(16);
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return visible.height;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getPreferredSize().height < getParent().getHeight();
    }

    private static final class Value {
        private final StatusEntry entry;
        private final JComponent component;
        private final Consumer<Evaluation> show;
        private boolean error;

        private Value(StatusEntry entry, JComponent component, Consumer<Evaluation> show) {
            this.entry = entry;
            this.component = component;
            this.show = show;
        }

        private void refresh(boolean running) {
            Evaluation evaluation = entry.evaluate(running);
            show.accept(evaluation);
            if (error != evaluation.isError()) {
                error = evaluation.isError();
                component.setForeground(error ? Palette.current().error : null);
            }
        }
    }

    /**
     * Row which keeps its height when the panel is narrower than its preferred width
     */
    private static final class Row extends JPanel {

        private Row(JComponent content) {
            super(new BorderLayout());
            add(content, BorderLayout.CENTER);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }
    }

    /**
     * Label as wide as the widest one of its group. The width is not constant, because fonts have different metrics after
     * the panel appears on a HiDPI screen.
     */
    private static final class AlignedLabel extends JLabel {
        private final List<AlignedLabel> group;

        private AlignedLabel(String text, List<AlignedLabel> group) {
            super(text);
            this.group = group;
            setFont(getFont().deriveFont(Font.BOLD));
            group.add(this);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            if (group != null) {
                group.forEach(label -> size.width = Math.max(size.width, label.getOwnWidth()));
            }
            return size;
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        private int getOwnWidth() {
            return super.getPreferredSize().width;
        }
    }

    /**
     * Thin frame with a thick left side
     */
    private static final class FieldBorder extends AbstractBorder {

        @Override
        public void paintBorder(Component c, Graphics graphics, int x, int y, int width, int height) {
            Graphics g = graphics.create();
            g.setColor(UIManager.getColor("Component.borderColor"));
            g.drawRect(x, y, width - 1, height - 1);
            g.fillRect(x, y, UIScale.scale(5), height);
            g.dispose();
        }

        @Override
        public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(UIScale.scale(2), UIScale.scale(8), UIScale.scale(2), UIScale.scale(3));
            return insets;
        }
    }
}
