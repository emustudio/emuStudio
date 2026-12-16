/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.Arrays;
import java.util.List;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

/**
 * Media of drives A: to D:, and the controller IRQ and DMA channel.
 */
final class SettingsDialog extends DialogBase {
    private static final Icon EMPTY_DISK = GUI.loadIcon("icons/disk-empty.png", SettingsDialog.class);
    private static final Icon MOUNTED_DISK = GUI.loadIcon("icons/disk-mounted.png", SettingsDialog.class);

    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final DriveEdit[] edits;
    private final JTextField imagePath;
    private final JComboBox<DiskGeometry> geometry = new JComboBox<>(DiskGeometry.values());
    private final JCheckBox readOnly = new JCheckBox("Write-protect image");
    private final JSpinner irq;
    private final JSpinner dmaChannel;
    private final JButton mountButton;
    private final JButton unmountAll;
    private final JTabbedPane tabs = new JTabbedPane();
    private DriveEdit selected;

    SettingsDialog(JFrame parent, String title, GUI gui, Dialogs dialogs, PluginSettings settings, DiskDrive[] drives) {
        super(parent, title + " settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        edits = Arrays.stream(drives).map(DriveEdit::new).toArray(DriveEdit[]::new);
        selected = edits[0];
        imagePath = gui.textField("", 38);
        imagePath.setFont(FONT_MONOSPACED);
        irq = new JSpinner(new SpinnerNumberModel(
                settings.getInt("irq").orElse(DeviceImpl.DEFAULT_IRQ).intValue(), 0, 7, 1));
        dmaChannel = new JSpinner(new SpinnerNumberModel(
                settings.getInt("dmaChannel").orElse(DeviceImpl.DEFAULT_DMA_CHANNEL).intValue(), 0, 3, 1));
        mountButton = gui.button("");
        unmountAll = gui.button("Unmount all");
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JButton browse = gui.button("Browse…");
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        browse.addActionListener(event -> browse());
        mountButton.addActionListener(event -> changeMount());
        imagePath.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                updateMountButton();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                updateMountButton();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                updateMountButton();
            }
        });
        unmountAll.addActionListener(event -> unmountAll());
        save.addActionListener(event -> save());
        getRootPane().setDefaultButton(save);

        JPanel media = gui.panel("insets dialog, fillx, wrap 2", "[][grow]", "");
        media.add(gui.label("Drive"));
        media.add(createDriveSelection(), "growx, gaptop 2, gapbottom 10");
        media.add(label("Image", imagePath));
        media.add(imagePath, "growx");
        media.add(browse, "skip 1, split 3");
        media.add(mountButton);
        media.add(unmountAll, "wrap");

        JPanel parameters = gui.section("Parameters", "insets dialog, fillx, wrap 2", "[][grow]", "");
        parameters.add(label("Disk size", geometry));
        parameters.add(geometry);
        parameters.add(readOnly, "skip 1, wrap");
        media.add(parameters, "span, growx, gaptop 10");

        JPanel routing = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        routing.add(label("IRQ", irq));
        routing.add(irq, "wmin 75, span 2, wrap");
        routing.add(label("DMA channel", dmaChannel));
        routing.add(dmaChannel, "wmin 75, span 2, wrap");

        JPanel content = gui.panel("insets 0, fill, wrap", "[grow]", "[grow][]");
        tabs.addTab("Drive settings", media);
        tabs.addTab("Connection with CPU", routing);
        content.add(tabs, "grow, wmin 600");
        JPanel actions = gui.panel("insets 0 12 12 12, fillx", "[grow]", "");
        actions.add(save, "align right");
        content.add(actions, "growx");
        selectDrive(selected);
        return content;
    }

    private JPanel createDriveSelection() {
        JPanel selection = gui.panel("insets 0, fillx", "[grow]", "");
        ButtonGroup buttons = new ButtonGroup();
        for (DriveEdit edit : edits) {
            JToggleButton button = new JToggleButton(edit.drive.name);
            buttons.add(button);
            edit.button = button;
            button.addActionListener(event -> {
                rememberEdits();
                selectDrive(edit);
            });
            selection.add(button, "sg drives, growx");
        }
        return selection;
    }

    private void rememberEdits() {
        selected.path = imagePath.getText().trim();
        selected.geometry = (DiskGeometry) geometry.getSelectedItem();
        selected.readOnly = readOnly.isSelected();
    }

    private void selectDrive(DriveEdit edit) {
        selected = edit;
        imagePath.setText(edit.path);
        imagePath.setCaretPosition(0);
        geometry.setSelectedItem(edit.geometry);
        readOnly.setSelected(edit.readOnly);
        edit.button.setSelected(true);
        updateMountButton();
        unmountAll.setEnabled(Arrays.stream(edits).anyMatch(d -> d.drive.isMounted()));
        for (DriveEdit driveEdit : edits) {
            driveEdit.button.setIcon(driveEdit.drive.isMounted() ? MOUNTED_DISK : EMPTY_DISK);
        }
    }

    private void updateMountButton() {
        boolean mounted = selected.drive.isMounted();
        boolean readyToMount = !mounted && !imagePath.getText().trim().isEmpty();
        mountButton.setText(readyToMount ? "Mount" : "Unmount");
        mountButton.setEnabled(mounted || readyToMount);
    }

    private void browse() {
        String current = imagePath.getText().trim();
        Path base = null;
        try {
            if (!current.isEmpty()) base = Path.of(current);
        } catch (InvalidPathException ignored) {
            // Let the picker replace invalid input.
        }
        dialogs.chooseFile("Open disk image", "Open", base, false,
                        List.of(new FileType("Disk images", "img", "dsk", "bin", "ima", "raw")))
                .ifPresent(path -> imagePath.setText(path.toString()));
    }

    private void changeMount() {
        rememberEdits();
        boolean mounted = selected.drive.isMounted();
        if (mounted || !selected.path.isEmpty()) {
            apply(selected, mounted ? "" : selected.path, selected.geometry, selected.readOnly);
        } else {
            imagePath.requestFocusInWindow();
        }
        selectDrive(selected);
    }

    private void unmountAll() {
        rememberEdits();
        for (DriveEdit edit : edits) {
            if (edit.drive.isMounted() && !apply(edit, "", edit.drive.geometry(), edit.drive.isReadOnly())) return;
            edit.path = "";
        }
        selectDrive(selected);
    }

    private void save() {
        try {
            irq.commitEdit();
            dmaChannel.commitEdit();
        } catch (ParseException error) {
            dialogs.showError("Enter IRQ 0–7 and DMA channel 0–3.", getTitle());
            tabs.setSelectedIndex(1);
            return;
        }
        rememberEdits();
        for (DriveEdit edit : edits) {
            if (edit.isChanged() && !apply(edit, edit.path, edit.geometry, edit.readOnly)) return;
        }
        settings.set("irq", (Integer) irq.getValue());
        settings.set("dmaChannel", (Integer) dmaChannel.getValue());
        dispose();
    }

    private boolean apply(DriveEdit edit, String path, DiskGeometry diskGeometry, boolean protect) {
        try {
            edit.drive.selectMedia(path.isEmpty() ? null : Path.of(path), diskGeometry, protect);
            edit.path = edit.drive.mountedImage();
            return true;
        } catch (IOException | RuntimeException error) {
            tabs.setSelectedIndex(0);
            selectDrive(edit);
            dialogs.showError("Could not change image for " + edit.drive.name + "\n" + error.getMessage(), "Mount image");
            imagePath.requestFocusInWindow();
            return false;
        }
    }

    private JLabel label(String text, JComponent field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        return label;
    }

    private static final class DriveEdit {
        final DiskDrive drive;
        String path;
        DiskGeometry geometry;
        boolean readOnly;
        JToggleButton button;

        DriveEdit(DiskDrive drive) {
            this.drive = drive;
            path = drive.mountedImage();
            geometry = drive.geometry();
            readOnly = drive.isReadOnly();
        }

        boolean isChanged() {
            return !path.equals(drive.mountedImage()) || geometry != drive.geometry() || readOnly != drive.isReadOnly();
        }
    }
}
