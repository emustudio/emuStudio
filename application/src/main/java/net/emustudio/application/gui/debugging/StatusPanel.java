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
package net.emustudio.application.gui.debugging;

import net.emustudio.application.Constants;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Dialogs;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Status of the CPU, built from the status entries of plugins, and the target frequency if the CPU can change it.
 * <p>
 * While the CPU runs, only entries which use just {@code state} and {@code freq} are refreshed, about twice a second;
 * other entries are blank.
 */
public class StatusPanel extends JPanel {
    private static final int LIVE_REFRESH_MILLIS = 500;
    private static final Font FONT_VALUE = Constants.FONT_MONOSPACED;
    private static final Font FONT_ERROR = FONT_VALUE.deriveFont(Font.ITALIC);

    private final List<Row> rows = new ArrayList<>();
    private final Timer liveTimer = new Timer(LIVE_REFRESH_MILLIS, e -> refreshLive());
    private final CPU cpu;
    private final CPUContext cpuContext;
    private final Dialogs dialogs;
    private final List<Double> choices = new ArrayList<>();
    private final JComboBox<String> cmbFrequency;
    private boolean updatingField;
    private boolean running;

    /**
     * @param cpu        CPU, or null
     * @param cpuContext context of the CPU, or null
     * @param entries    status entries of plugins, in order
     */
    public StatusPanel(CPU cpu, CPUContext cpuContext, List<DebuggingImpl.StatusEntry> entries, Dialogs dialogs) {
        super(new BorderLayout());
        this.cpu = cpu;
        this.cpuContext = cpuContext;
        this.dialogs = Objects.requireNonNull(dialogs);
        boolean adjustable = cpu != null && cpuContext != null && !Double.isNaN(cpuContext.getTargetFrequencyKHz());
        this.cmbFrequency = adjustable ? createFrequencyField() : null;

        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        int y = 0;
        if (cmbFrequency != null) {
            y = addGroup(content, "Speed", y);
            JLabel label = new JLabel("Target:");
            label.setLabelFor(cmbFrequency);
            content.add(label, labelConstraints(y));
            content.add(cmbFrequency, valueConstraints(y++));
        }
        Map<String, List<DebuggingImpl.StatusEntry>> groups = new LinkedHashMap<>();
        entries.forEach(e -> groups.computeIfAbsent(e.getGroup(), g -> new ArrayList<>()).add(e));
        for (Map.Entry<String, List<DebuggingImpl.StatusEntry>> group : groups.entrySet()) {
            y = addGroup(content, group.getKey(), y);
            for (DebuggingImpl.StatusEntry entry : group.getValue()) {
                JLabel value = new JLabel(" ");
                value.setFont(FONT_VALUE);
                value.setToolTipText(entry.getExpression().getSource());
                content.add(new JLabel(entry.getLabel() + ":"), labelConstraints(y));
                content.add(value, valueConstraints(y++));
                rows.add(new Row(entry, value));
            }
        }
        if (y == 0) {
            JLabel hint = new JLabel((cpu == null) ? "The computer has no CPU." : "The CPU shows no values.");
            hint.setForeground(Constants.HINT_COLOR);
            content.add(hint, labelConstraints(y++));
        }
        GridBagConstraints filler = new GridBagConstraints();
        filler.gridy = y;
        filler.weighty = 1;
        content.add(Box.createGlue(), filler);

        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(scroll, BorderLayout.CENTER);
        refresh();
    }

    /**
     * Shows current values. Called in the event dispatch thread while the CPU is not running.
     */
    public void refresh() {
        for (Row row : rows) {
            row.show(running ? Evaluation.BLANK : row.entry.getExpression().evaluateCurrent());
        }
        if (running) {
            refreshLive();
        }
        refreshTarget();
    }

    /**
     * Switches between refreshing only live entries while the CPU runs, and showing all of them.
     */
    public void setRunning(boolean running) {
        if (this.running == running) {
            return;
        }
        this.running = running;
        if (running) {
            liveTimer.start();
        } else {
            liveTimer.stop();
        }
        refresh();
    }

    @Override
    public void removeNotify() {
        liveTimer.stop();
        super.removeNotify();
    }

    private void refreshLive() {
        for (Row row : rows) {
            if (row.entry.getExpression().isLive()) {
                row.show(row.entry.getExpression().evaluateCurrent());
            }
        }
        refreshTarget(); // a plugin could change it
    }

    private void refreshTarget() {
        if (cmbFrequency != null && !cmbFrequency.isPopupVisible()
                && !cmbFrequency.getEditor().getEditorComponent().hasFocus()) {
            showTarget(cpuContext.getTargetFrequencyKHz(), cmbFrequency);
        }
    }

    private JComboBox<String> createFrequencyField() {
        cpu.getDescriptor().getSetting(AbstractCPU.FREQUENCY_SETTING)
                .ifPresent(setting -> setting.getChoices().forEach(c -> choices.add(((Number) c).doubleValue())));
        JComboBox<String> combo = new JComboBox<>();
        if (choices.isEmpty()) {
            combo.setEditable(true);
            combo.addItem("unlimited");
            combo.setToolTipText("Frequency in kHz, MHz or GHz, or unlimited. Press Enter to apply it.");
            combo.getEditor().getEditorComponent().addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    applyFrequency();
                }
            });
        } else {
            choices.forEach(c -> combo.addItem(formatTarget(c)));
            combo.setToolTipText("Frequency of the CPU");
        }
        combo.addActionListener(e -> {
            // An editable combo reports typing as "comboBoxChanged" too, but then nothing in the list is selected
            boolean picked = !combo.isEditable() || combo.getSelectedIndex() >= 0;
            if (!updatingField && (picked || "comboBoxEdited".equals(e.getActionCommand()))) {
                applyFrequency();
            }
        });
        showTarget(cpuContext.getTargetFrequencyKHz(), combo);
        return combo;
    }

    private void showTarget(double kHz, JComboBox<String> combo) {
        updatingField = true;
        try {
            combo.setSelectedItem(formatTarget(kHz));
        } finally {
            updatingField = false;
        }
    }

    private void applyFrequency() {
        double current = cpuContext.getTargetFrequencyKHz();
        String text = String.valueOf(cmbFrequency.isEditable()
                ? cmbFrequency.getEditor().getItem()
                : cmbFrequency.getSelectedItem());
        String message;
        try {
            int index = cmbFrequency.getSelectedIndex();
            double kHz = (cmbFrequency.isEditable() || index < 0) ? parseTarget(text) : choices.get(index);
            if (Double.compare(kHz, current) != 0) {
                cpu.setTargetFrequencyKHz(kHz);
            }
            showTarget(cpuContext.getTargetFrequencyKHz(), cmbFrequency);
            return;
        } catch (NumberFormatException e) {
            message = "'" + text.strip() + "' is not a frequency. Enter, for example, 2 MHz, 500 kHz or unlimited.";
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            message = e.getMessage();
        }
        // Restore the field first, so that losing focus to the dialog does not report the error again
        showTarget(current, cmbFrequency);
        dialogs.showError(message, "CPU frequency");
    }

    /**
     * @param text frequency with an optional unit kHz, MHz or GHz; kHz if it is missing. "unlimited" is infinity.
     * @return frequency in kHz
     * @throws NumberFormatException if the text is not a frequency
     */
    static double parseTarget(String text) {
        String value = text.strip().toLowerCase(Locale.ROOT);
        if (value.equals("unlimited")) {
            return Double.POSITIVE_INFINITY;
        }
        int exponent = 0;
        if (value.endsWith("ghz")) {
            exponent = 6;
        } else if (value.endsWith("mhz")) {
            exponent = 3;
        }
        if (value.endsWith("hz")) {
            if (value.length() < 3 || "gmk".indexOf(value.charAt(value.length() - 3)) < 0) {
                throw new NumberFormatException("Unknown unit: " + text);
            }
            value = value.substring(0, value.length() - 3).strip();
        }
        if (!value.matches("[0-9]*\\.?[0-9]+|[0-9]+\\.")) {
            throw new NumberFormatException("Not a frequency: " + text);
        }
        return new BigDecimal(value).scaleByPowerOfTen(exponent).doubleValue();
    }

    static String formatTarget(double kHz) {
        if (Double.isInfinite(kHz)) {
            return "unlimited";
        }
        int exponent = 0;
        String unit = "kHz";
        if (kHz >= 1_000_000) {
            exponent = 6;
            unit = "GHz";
        } else if (kHz >= 1_000) {
            exponent = 3;
            unit = "MHz";
        }
        // Dividing in decimal keeps the text exact, so that parsing it gives the same frequency
        return BigDecimal.valueOf(kHz).scaleByPowerOfTen(-exponent).stripTrailingZeros().toPlainString() + " " + unit;
    }

    private static int addGroup(JPanel content, String title, int y) {
        JLabel label = new JLabel(title);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        JPanel header = new JPanel(new BorderLayout(6, 0));
        header.add(label, BorderLayout.WEST);
        JSeparator separator = new JSeparator();
        JPanel line = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        line.add(separator, c);
        header.add(line, BorderLayout.CENTER);

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = y;
        constraints.gridwidth = 2;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets((y == 0) ? 0 : 8, 0, 2, 0);
        content.add(header, constraints);
        return y + 1;
    }

    private static GridBagConstraints labelConstraints(int y) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = y;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(1, 8, 1, 8);
        return c;
    }

    private static GridBagConstraints valueConstraints(int y) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 1;
        c.gridy = y;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(1, 0, 1, 0);
        return c;
    }

    private static final class Row {
        final DebuggingImpl.StatusEntry entry;
        final JLabel value;

        Row(DebuggingImpl.StatusEntry entry, JLabel value) {
            this.entry = entry;
            this.value = value;
        }

        void show(Evaluation evaluation) {
            String text = evaluation.getText();
            value.setText(text.isEmpty() ? " " : text);
            value.setFont(evaluation.isError() ? FONT_ERROR : FONT_VALUE);
            value.setForeground(evaluation.isError() ? Constants.ERROR_COLOR : UIManager.getColor("Label.foreground"));
        }
    }
}
