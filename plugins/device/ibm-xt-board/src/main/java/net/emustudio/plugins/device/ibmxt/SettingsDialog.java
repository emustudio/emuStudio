/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.List;

final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;

    SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, PluginSettings settings) {
        super(parent, "IBM PC/XT motherboard settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JTextField bios = gui.textField(settings.getString(DeviceImpl.FIRMWARE_FILE_NAME).orElse(DeviceImpl.DEFAULT_FIRMWARE), 48);
        JTextField keys = gui.textField(settings.getString(DeviceImpl.INPUT_FILE_NAME).orElse(""), 48);
        int delayMillis = settings.getInt(DeviceImpl.INPUT_DELAY_MILLIS).orElse(DeviceImpl.DEFAULT_INPUT_DELAY_MILLIS);
        JSpinner delay = new JSpinner(new SpinnerNumberModel(delayMillis, 0, Integer.MAX_VALUE, 100));
        JComboBox<Integer> ram = new JComboBox<>();
        for (int size = XtMemory.RAM_BANK_KIB; size <= XtMemory.DEFAULT_RAM_KIB; size += XtMemory.RAM_BANK_KIB) {
            ram.addItem(size);
        }
        ram.setSelectedItem(settings.getInt(DeviceImpl.CONVENTIONAL_RAM_KIB).orElse(XtMemory.DEFAULT_RAM_KIB));
        ram.setToolTipText("Applies at the next reset");
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        JPanel systemBios = gui.section("System", "insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        systemBios.add(label("BIOS ROM", bios));
        systemBios.add(bios);
        systemBios.add(browse("Select a BIOS ROM", bios, new FileType("ROM images", "bin", "rom")));
        systemBios.add(label("Conventional RAM", ram));
        systemBios.add(ram, "split 2, growx 0");
        systemBios.add(gui.label("KiB"));
        panel.add(systemBios, "span, growx, wrap");

        JPanel input = gui.section("Redirect input", "insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        input.add(label("Input file name:", keys));
        input.add(keys);
        input.add(browse("Select input file", keys, new FileType("Text files", "txt")));
        input.add(label("Input delay:", delay));
        input.add(delay, "span 2, split 2, w 90!, gapright 6");
        input.add(gui.label("ms"), "wrap");
        keys.setToolTipText("Optional ASCII text file to type on the XT keyboard");
        delay.setToolTipText("Time after reset before replaying keyboard input from the file");
        panel.add(input, "span, growx, wrap");

        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                delay.commitEdit();
                DeviceImpl.firmware(Path.of(bios.getText().trim()));
                String keyPath = keys.getText().trim();
                if (!keyPath.isEmpty()) {
                    Path path = Path.of(keyPath);
                    if (!Files.isRegularFile(path)) throw new IOException("Input file is missing");
                    XtKeyboard.readScript(path);
                }
                settings.set(DeviceImpl.FIRMWARE_FILE_NAME, bios.getText().trim());
                settings.set(DeviceImpl.CONVENTIONAL_RAM_KIB, (Integer) ram.getSelectedItem());
                settings.set(DeviceImpl.INPUT_FILE_NAME, keyPath);
                settings.set(DeviceImpl.INPUT_DELAY_MILLIS, (Integer) delay.getValue());
                dispose();
            } catch (ParseException error) {
                dialogs.showError("Enter a nonnegative input delay in milliseconds.", getTitle());
                delay.requestFocusInWindow();
            } catch (IOException | RuntimeException error) {
                dialogs.showError(error.getMessage(), getTitle());
            }
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }

    private JButton browse(String title, JTextField field, FileType type) {
        JButton browse = gui.button("Browse…");
        browse.getAccessibleContext().setAccessibleName(title);
        browse.addActionListener(event -> dialogs.chooseFile(title, "Select", null, false, List.of(type))
                .ifPresent(path -> field.setText(path.toString())));
        return browse;
    }

    private JLabel label(String text, JComponent field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        return label;
    }
}
