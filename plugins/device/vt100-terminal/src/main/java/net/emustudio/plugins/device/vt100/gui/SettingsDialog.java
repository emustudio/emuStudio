/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.gui;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.vt100.Display;
import net.emustudio.plugins.device.vt100.TerminalSettings;

import javax.swing.*;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public final class SettingsDialog extends DialogBase {
    private final GUI gui;
    private final TerminalSettings settings;
    private final Display display;
    private final Dialogs dialogs;
    private final JTextField txtInputFile = new JTextField();
    private final JTextField txtOutputFile = new JTextField();
    private final JTextField txtColumns = new JTextField();
    private final JTextField txtRows = new JTextField();
    private final JSpinner spnInputDelay = new JSpinner();

    public SettingsDialog(JFrame parent, TerminalSettings settings, Display display, Dialogs dialogs, GUI gui) {
        super(parent, "VT100 Terminal Settings", false);
        this.gui = gui;

        this.settings = Objects.requireNonNull(settings);
        this.display = Objects.requireNonNull(display);
        this.dialogs = Objects.requireNonNull(dialogs);

        setResizable(false);
        readSettings();
        buildContent();
    }

    private void readSettings() {
        txtColumns.setText(String.valueOf(settings.getColumns()));
        txtRows.setText(String.valueOf(settings.getRows()));
        txtInputFile.setText(settings.getInputPath().toString());
        txtOutputFile.setText(settings.getOutputPath().toString());
        spnInputDelay.setValue(settings.getInputReadDelayMillis());
    }

    @Override
    protected JComponent initializeComponents() {
        spnInputDelay.setModel(new SpinnerNumberModel(0, 0, null, 100));

        // Terminal size section
        JButton btnColumnsDefault = gui.button("Set default");
        JButton btnRowsDefault = gui.button("Set default");
        btnColumnsDefault.addActionListener(e -> txtColumns.setText(String.valueOf(TerminalSettings.DEFAULT_COLUMNS)));
        btnRowsDefault.addActionListener(e -> txtRows.setText(String.valueOf(TerminalSettings.DEFAULT_ROWS)));

        JPanel panelSize = gui.section("Terminal size", "insets dialog", "[][64!][]", "[][][]");
        panelSize.add(gui.label("Terminal size changes will clear current content."), "span, wrap");
        panelSize.add(gui.label("Columns:"));
        panelSize.add(txtColumns, "growx");
        panelSize.add(btnColumnsDefault, "wrap");
        panelSize.add(gui.label("Rows:"));
        panelSize.add(txtRows, "growx");
        panelSize.add(btnRowsDefault, "wrap");

        // Redirect I/O section
        JButton btnBrowseInputFile = gui.button("Browse...");
        btnBrowseInputFile.addActionListener(e -> dialogs
                .chooseFile("Select input file", "Select", null, false, List.of())
                .ifPresent(p -> txtInputFile.setText(p.toString())));
        JButton btnBrowseOutputFile = gui.button("Browse...");
        btnBrowseOutputFile.addActionListener(e -> dialogs
                .chooseFile("Select output file", "Select", null, false, List.of())
                .ifPresent(p -> txtOutputFile.setText(p.toString())));

        JPanel panelRedirectIO = gui.section("Redirect I/O", "insets dialog", "[][grow][]", "[][][][]");
        panelRedirectIO.add(gui.label("In No GUI mode, input/output will be redirected to files."), "span, h 30!, wrap");
        panelRedirectIO.add(gui.label("Input file:"));
        panelRedirectIO.add(txtInputFile, "growx");
        panelRedirectIO.add(btnBrowseInputFile, "wrap");
        panelRedirectIO.add(gui.label("Output file:"));
        panelRedirectIO.add(txtOutputFile, "growx");
        panelRedirectIO.add(btnBrowseOutputFile, "wrap");
        panelRedirectIO.add(gui.label("Input delay:"));
        panelRedirectIO.add(spnInputDelay, "split 2, w 64!");
        panelRedirectIO.add(gui.label("ms"), "wrap");

        // Save button
        JButton btnSave = gui.button("Save");
        gui.buttonMakePrimary(btnSave);
        btnSave.addActionListener(e -> save());

        JPanel content = gui.panel("insets dialog", "[grow]", "[][][]");
        content.add(panelSize, "growx, wrap");
        content.add(panelRedirectIO, "growx, wrap");
        content.add(btnSave, "align right");

        return content;
    }

    private void save() {
        String inputFile = txtInputFile.getText().trim();
        String outputFile = txtOutputFile.getText().trim();
        if (!inputFile.isEmpty() && !outputFile.isEmpty()
                && Path.of(inputFile).toAbsolutePath().normalize().equals(Path.of(outputFile).toAbsolutePath().normalize())) {
            dialogs.showError("Input and output file names cannot point to the same file", "VT100-terminal settings");
            txtInputFile.grabFocus();
            return;
        }

        int rows = parsePositive(txtRows, "rows");
        if (rows == 0) {
            return;
        }
        int columns = parsePositive(txtColumns, "columns");
        if (columns == 0) {
            return;
        }

        settings.setInputPath(Path.of(inputFile));
        settings.setOutputPath(Path.of(outputFile));
        settings.setInputReadDelayMillis((Integer) spnInputDelay.getValue());
        settings.setSize(columns, rows);
        settings.write();
        display.setSize(columns, rows);
        dispose();
    }

    private int parsePositive(JTextField field, String name) {
        try {
            int value = Numbers.parseRadix(field.getText());
            if (value > 0) {
                return value;
            }
        } catch (NumberFormatException ignored) {
        }
        dialogs.showError("Could not parse " + name + " (expected positive integer number)", "VT100-terminal settings");
        field.grabFocus();
        return 0;
    }
}
