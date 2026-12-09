/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.compiler.Compiler.OutputFormat;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

final class AssemblerSettingsDialog extends DialogBase {
    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final GUI gui;
    private final JComboBox<OutputFormat> formats = new JComboBox<>(OutputFormat.values());
    private final JTextField tapeName;
    private final JCheckBox turbo = new JCheckBox("Use custom data timings");
    private final Map<TzxTiming.Field, JTextField> timingInputs = new EnumMap<>(TzxTiming.Field.class);

    AssemblerSettingsDialog(JFrame parent, ApplicationApi application, PluginSettings settings) {
        super(parent, "Assembler settings", true);
        this.settings = settings;
        dialogs = application.getDialogs();
        gui = application.getGUI();
        String saved = settings.getString(AssemblerOutput.FORMAT_KEY).orElse(OutputFormat.HEX.name());
        formats.setSelectedItem(Arrays.stream(OutputFormat.values())
                .filter(format -> format.name().equalsIgnoreCase(saved)).findFirst().orElse(null));
        tapeName = gui.textField(settings.getString(AssemblerOutput.TAPE_NAME_KEY).orElse(""), 14);
        tapeName.setToolTipText("Leave blank to use the output filename.");
        turbo.setSelected(settings.getBoolean(TzxTiming.TURBO_KEY).orElse(false));
        for (TzxTiming.Field field : TzxTiming.Field.values()) {
            int value = settings.getInt(field.key).orElse(field.defaultValue);
            timingInputs.put(field, gui.textField(Integer.toString(value), 7));
        }
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel content = gui.panel("insets dialog, wrap 2", "[][grow,fill]", "");
        content.add(gui.label("Output format"));
        content.add(formats);
        content.add(gui.label("Tape name"));
        content.add(tapeName);
        JPanel timing = gui.section("TZX timings", "wrap 2", "[][grow,fill]", "");
        timing.add(turbo, "span 2");
        timingInputs.forEach((field, input) -> {
            timing.add(gui.label(field.label));
            timing.add(input);
        });
        content.add(timing, "span 2, growx");

        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> saveSettings());
        getRootPane().setDefaultButton(save);
        content.add(cancel, "span 2, split 2, align right, gaptop 12");
        content.add(save);

        save.setEnabled(formats.getSelectedIndex() >= 0);
        formats.addActionListener(event -> {
            save.setEnabled(formats.getSelectedIndex() >= 0);
            updateFields();
        });
        turbo.addActionListener(event -> updateFields());
        updateFields();
        return content;
    }

    private void updateFields() {
        boolean tzx = formats.getSelectedItem() == OutputFormat.TZX;
        tapeName.setEnabled(tzx || formats.getSelectedItem() == OutputFormat.TAP);
        turbo.setEnabled(tzx);
        timingInputs.forEach((field, input) -> input.setEnabled(tzx && (turbo.isSelected() || field == TzxTiming.Field.PAUSE)));
    }

    private void saveSettings() {
        try {
            Map<TzxTiming.Field, Integer> values = new EnumMap<>(TzxTiming.Field.class);
            timingInputs.forEach((field, input) -> values.put(field, readTiming(field, input)));
            TzxTiming timing = new TzxTiming(turbo.isSelected(), values);
            OutputFormat format = formats.getItemAt(formats.getSelectedIndex());
            settings.set(AssemblerOutput.FORMAT_KEY, format.name().toLowerCase(Locale.ROOT));
            settings.set(AssemblerOutput.TAPE_NAME_KEY, tapeName.getText());
            settings.set(TzxTiming.TURBO_KEY, timing.turbo);
            values.forEach((field, value) -> settings.set(field.key, value));
            dispose();
        } catch (IllegalArgumentException | CannotUpdateSettingException failure) {
            dialogs.showError(failure.getMessage(), "Assembler settings");
        }
    }

    private static int readTiming(TzxTiming.Field field, JTextField input) {
        try {
            return Integer.parseInt(input.getText().strip());
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(field.label + " must be a whole number", failure);
        }
    }
}
