/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910.gui;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.ay38910.AyPortWiring;
import net.emustudio.plugins.device.ay38910.AyPortWiring.Field;

import javax.swing.*;
import java.util.EnumMap;

import static net.emustudio.plugins.device.ay38910.AyPortWiring.Field.*;

public class AyPortSettingsDialog extends DialogBase {
    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final GUI gui;
    private final AyPortWiring.Preset initialPreset;
    private final EnumMap<Field, JTextField> fields = new EnumMap<>(Field.class);

    public AyPortSettingsDialog(JFrame parent, PluginSettings settings, Dialogs dialogs, GUI gui) {
        super(parent, "AY-3-8910 Settings", false);
        this.settings = settings;
        this.dialogs = dialogs;
        this.gui = gui;
        for (Field field : Field.values()) {
            fields.put(field, gui.textField("", field == READBACK_PORTS ? 16 : 8));
        }
        fields.get(READBACK_PORTS).setToolTipText("Separate readback ports with commas, for example 0xFFFD, 0xBFFD.");
        fields.get(ADDRESS_MASK).setToolTipText("Bits set in the mask must match the configured port address.");
        AyPortWiring wiring = AyPortWiring.load(settings);
        initialPreset = wiring.matchingPreset().orElse(null);
        loadFields(wiring);
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JComboBox<AyPortWiring.Preset> presets = new JComboBox<>(AyPortWiring.Preset.values());
        presets.setSelectedItem(initialPreset);
        JButton load = gui.button("Load");
        load.setEnabled(initialPreset != null);
        presets.addActionListener(event -> load.setEnabled(presets.getSelectedIndex() >= 0));
        load.addActionListener(event -> {
            AyPortWiring.Preset preset = (AyPortWiring.Preset) presets.getSelectedItem();
            if (preset != null) {
                loadFields(preset.wiring);
            }
        });

        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> saveSettings());
        getRootPane().setDefaultButton(save);

        JPanel content = gui.panel("insets dialog, fillx", "[][grow][]", "");
        addLabeledField(content, "Preset", presets, "growx");
        content.add(load, "wrap");

        JPanel ports = gui.section("Ports", "insets 8, fillx", "[][grow]", "");
        fields.forEach((field, input) -> {
            if (field == ADDRESS_MASK) {
                ports.add(new JSeparator(), "span, growx, gaptop 3, gapbottom 4, wrap");
            }
            addLabeledField(ports, field.label, input, "growx, wrap");
        });
        content.add(ports, "span, growx, gaptop 6, wrap");
        content.add(save, "span, align right");
        return content;
    }

    private void addLabeledField(JPanel content, String text, JComponent field, String constraints) {
        JLabel label = gui.label(text + ":");
        label.setLabelFor(field);
        content.add(label);
        content.add(field, constraints);
    }

    private void loadFields(AyPortWiring wiring) {
        fields.get(SELECT_PORT).setText(wiring.selectText());
        fields.get(DATA_PORT).setText(wiring.dataText());
        fields.get(READBACK_PORTS).setText(wiring.readbackText());
        fields.get(ADDRESS_MASK).setText(wiring.maskText());
    }

    private void saveSettings() {
        try {
            AyPortWiring.parse(fields.get(SELECT_PORT).getText(), fields.get(DATA_PORT).getText(),
                    fields.get(READBACK_PORTS).getText(), fields.get(ADDRESS_MASK).getText()).save(settings);
            dispose();
        } catch (AyPortWiring.InvalidWiringException e) {
            dialogs.showError(e.getMessage(), "Invalid AY port wiring");
            fields.get(e.field).requestFocusInWindow();
        } catch (CannotUpdateSettingException e) {
            dialogs.showError(e.getMessage(), "Could not save AY port wiring");
        }
    }
}
