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
package net.emustudio.application.gui.recording;

import net.emustudio.application.Constants;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.RecordingOptions;
import net.emustudio.application.recording.Recordings;
import net.emustudio.emulib.number.Numbers;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.Locale;
import java.util.Optional;

/**
 * Asks what to record.
 */
final class NewRecordingDialog extends JDialog {
    private static final String TITLE = "New recording";
    private static final int KEEP_LAST = 0;
    private static final int KEEP_FIRST = 1;
    private static final int KEEP_ALL = 2;

    private final RecordingHeader header;
    private final long maxAddress;
    private final JComboBox<String> cmbKeep = new JComboBox<>(new String[]{"Last", "First", "All, to a file"});
    private final JSpinner spnCount = new JSpinner(new SpinnerNumberModel(
            Long.valueOf(RecordingOptions.DEFAULT_COUNT), Long.valueOf(1), Long.valueOf(RecordingOptions.MAX_COUNT),
            Long.valueOf(100)
    ));
    private final JLabel lblInstructions = new JLabel("instructions");
    private final JLabel lblFile = new JLabel("File:");
    private final JTextField txtFile = new JTextField(26);
    private final JButton btnBrowse = new JButton("Browse...");
    private final JCheckBox chkRange = new JCheckBox("Only instructions at addresses");
    private final JLabel lblFrom = new JLabel("From:");
    private final JTextField txtFrom = new JTextField(10);
    private final JLabel lblTo = new JLabel("To:");
    private final JTextField txtTo = new JTextField(10);
    private final JLabel lblError = new JLabel(" ");

    private Path confirmedFile;
    private Path directory;
    private RecordingOptions result;

    private NewRecordingDialog(Window parent, RecordingHeader header, RecordingOptions previous, Path directory) {
        super(parent, TITLE, ModalityType.APPLICATION_MODAL);
        this.header = header;
        this.maxAddress = (1L << header.getAddressBits()) - 1;
        this.directory = directory;

        spnCount.setEditor(new JSpinner.NumberEditor(spnCount, "#,##0"));
        txtFrom.setText(header.formatAddress(0));
        txtTo.setText(Numbers.formatHex(maxAddress, header.getAddressBits()));
        txtFrom.setToolTipText("First address; for example 0x100 or 256");
        txtTo.setToolTipText("Last address; for example 0x1FF or 511");
        lblError.setForeground(Constants.ERROR_COLOR);
        if (previous != null) {
            fill(previous);
        }
        cmbKeep.addActionListener(e -> updateFields());
        chkRange.addActionListener(e -> updateFields());
        btnBrowse.addActionListener(e -> browse());
        lblFile.setLabelFor(txtFile);
        lblFrom.setLabelFor(txtFrom);
        lblTo.setLabelFor(txtTo);
        cmbKeep.getAccessibleContext().setAccessibleName("Keep");
        spnCount.getAccessibleContext().setAccessibleName("Number of instructions");

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        updateFields();
        pack();
        setResizable(false);
        setLocationRelativeTo(parent);
    }

    /**
     * @param previous  options of the previous recording, or null
     * @param directory where to look for a file first
     * @return options of the new recording; empty if the user cancelled it
     */
    static Optional<RecordingOptions> ask(Component parent, RecordingHeader header, RecordingOptions previous,
                                          Path directory) {
        NewRecordingDialog dialog = new NewRecordingDialog(
                parent == null ? null : SwingUtilities.getWindowAncestor(parent), header, previous, directory
        );
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.result);
    }

    private JPanel createContent() {
        JLabel lblKeep = new JLabel("Keep:");
        lblKeep.setLabelFor(cmbKeep);
        JLabel lblHint = new JLabel(
                "<html><body style='width: 360px'>The emulation runs slower while it is recorded. Recorded "
                        + "instructions are shown when the emulation stops.</body></html>"
        );
        lblHint.setForeground(Constants.HINT_COLOR);

        JButton btnRecord = new JButton("Record");
        JButton btnCancel = new JButton("Cancel");
        btnRecord.addActionListener(e -> record());
        btnCancel.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(btnRecord);

        JPanel fields = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.LINE_START;

        c.gridy = 0;
        fields.add(lblKeep, c);
        JPanel keep = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        keep.add(cmbKeep);
        keep.add(Box.createHorizontalStrut(6));
        keep.add(spnCount);
        keep.add(Box.createHorizontalStrut(6));
        keep.add(lblInstructions);
        c.gridwidth = 4;
        fields.add(keep, c);

        c.gridy = 1;
        c.gridwidth = 1;
        fields.add(lblFile, c);
        JPanel filePanel = new JPanel(new BorderLayout(6, 0));
        filePanel.add(txtFile, BorderLayout.CENTER);
        filePanel.add(btnBrowse, BorderLayout.EAST);
        c.gridwidth = 4;
        c.fill = GridBagConstraints.HORIZONTAL;
        fields.add(filePanel, c);

        c.gridy = 2;
        c.fill = GridBagConstraints.NONE;
        c.insets = new Insets(10, 0, 3, 3);
        fields.add(chkRange, c);

        c.gridy = 3;
        c.gridwidth = 1;
        c.insets = new Insets(3, 3, 3, 3);
        fields.add(lblFrom, c);
        fields.add(txtFrom, c);
        fields.add(lblTo, c);
        c.weightx = 1;
        fields.add(txtTo, c);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
        buttons.add(btnRecord);
        buttons.add(btnCancel);

        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.add(lblHint, BorderLayout.NORTH);
        south.add(lblError, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(fields, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        return content;
    }

    private void fill(RecordingOptions options) {
        switch (options.getKeep()) {
            case LAST:
                cmbKeep.setSelectedIndex(KEEP_LAST);
                spnCount.setValue(options.getCount());
                break;
            case FIRST:
                cmbKeep.setSelectedIndex(KEEP_FIRST);
                spnCount.setValue(options.getCount());
                break;
            default:
                cmbKeep.setSelectedIndex(KEEP_ALL);
        }
        options.getFile().ifPresent(path -> txtFile.setText(path.toString()));
        if (options.hasRange()) {
            chkRange.setSelected(true);
            txtFrom.setText(header.formatAddress(options.getFrom()));
            txtTo.setText(header.formatAddress(options.getTo()));
        }
    }

    private void updateFields() {
        boolean toFile = cmbKeep.getSelectedIndex() == KEEP_ALL;
        spnCount.setEnabled(!toFile);
        lblInstructions.setEnabled(!toFile);
        lblFile.setEnabled(toFile);
        txtFile.setEnabled(toFile);
        btnBrowse.setEnabled(toFile);
        lblFrom.setEnabled(chkRange.isSelected());
        txtFrom.setEnabled(chkRange.isSelected());
        lblTo.setEnabled(chkRange.isSelected());
        txtTo.setEnabled(chkRange.isSelected());
        lblError.setText(" ");
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Record to file");
        chooser.setFileFilter(new FileNameExtensionFilter("emuStudio recordings", Recordings.EXTENSION));
        Optional<Path> typed;
        try {
            typed = typedFile();
        } catch (IllegalArgumentException e) {
            typed = Optional.empty();
        }
        if (typed.isPresent()) {
            chooser.setSelectedFile(typed.get().toFile());
        } else if (directory != null) {
            chooser.setCurrentDirectory(directory.toFile());
        }
        while (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path chosen = withExtension(chooser.getSelectedFile().toPath());
            if (canWrite(chosen)) {
                directory = chosen.getParent();
                txtFile.setText(chosen.toString());
                lblError.setText(" ");
                return;
            }
        }
    }

    private Optional<Path> typedFile() {
        String text = txtFile.getText().trim();
        if (text.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(withExtension(Path.of(text).toAbsolutePath()));
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("The file name is not valid.");
        }
    }

    private static Path withExtension(Path path) {
        String name = path.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith("." + Recordings.EXTENSION)
                ? path : path.resolveSibling(name + "." + Recordings.EXTENSION);
    }

    private boolean canWrite(Path path) {
        if (path.equals(confirmedFile) || Files.notExists(path)) {
            confirmedFile = path;
            return true;
        }
        if (JOptionPane.showConfirmDialog(
                this, "File " + path + " already exists. Overwrite it?", TITLE, JOptionPane.YES_NO_OPTION
        ) == JOptionPane.YES_OPTION) {
            confirmedFile = path;
            return true;
        }
        return false;
    }

    private void record() {
        try {
            RecordingOptions options;
            switch (cmbKeep.getSelectedIndex()) {
                case KEEP_LAST:
                    options = RecordingOptions.last(count());
                    break;
                case KEEP_FIRST:
                    options = RecordingOptions.first(count());
                    break;
                default:
                    Path file = typedFile().orElseThrow(() -> new IllegalArgumentException("Choose the file."));
                    if (!canWrite(file)) {
                        return;
                    }
                    options = RecordingOptions.toFile(file);
            }
            if (chkRange.isSelected()) {
                int from = address(txtFrom);
                int to = address(txtTo);
                if (to < from) {
                    throw new IllegalArgumentException("The first address must not be higher than the last one.");
                }
                options = options.withRange(from, to);
            }
            result = options;
            dispose();
        } catch (IllegalArgumentException e) {
            lblError.setText(e.getMessage());
        }
    }

    private long count() {
        try {
            spnCount.commitEdit();
        } catch (ParseException e) {
            throw new IllegalArgumentException(String.format(
                    Locale.ROOT, "Enter the number of instructions, from 1 to %,d.", RecordingOptions.MAX_COUNT
            ));
        }
        return ((Number) spnCount.getValue()).longValue();
    }

    private int address(JTextField field) {
        long address;
        try {
            address = Numbers.parseLong(field.getText().trim());
        } catch (NumberFormatException e) {
            address = -1;
        }
        if (address < 0 || address > maxAddress) {
            field.requestFocusInWindow();
            throw new IllegalArgumentException("Enter an address from " + header.formatAddress(0) + " to "
                    + Numbers.formatHex(maxAddress, header.getAddressBits()) + ".");
        }
        return (int) address;
    }
}
