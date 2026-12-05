/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk.gui;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcdisk.DiskDrive;
import net.emustudio.plugins.device.pcdisk.DiskGeometry;
import net.emustudio.plugins.device.pcdisk.XebecSettings;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

/**
 * Media settings for a fixed disk or a group of floppy drives.
 */
public final class SettingsDialog extends DialogBase {
    private static final Icon EMPTY_DISK = GUI.loadIcon("icons/disk-empty.png", SettingsDialog.class);
    private static final Icon MOUNTED_DISK = GUI.loadIcon("icons/disk-mounted.png", SettingsDialog.class);

    private final GUI gui;
    private final Dialogs dialogs;
    private final Map<String, DriveEdit> edits = new LinkedHashMap<>();
    private final XebecSettings controllerSettings;
    private final JTextField imagePath;
    private final JComboBox<DiskGeometry> geometry;
    private final JCheckBox readOnly = new JCheckBox("Write-protect image");
    private final JButton mountButton;
    private final JButton unmountAll;
    private final JTabbedPane tabs;
    private String selectedDrive;

    /**
     * Create a settings window for all drives attached to a controller.
     *
     * @param parent   application window
     * @param title    title of the device
     * @param gui      emuStudio component factory
     * @param dialogs  emuStudio file picker and messages
     * @param drives   drive labels and their attached drives, starting with the drive shown when opened
     * @param controllerSettings controller routing and option ROM fields
     */
    public SettingsDialog(JFrame parent, String title, GUI gui, Dialogs dialogs, Map<String, DiskDrive> drives,
                          XebecSettings controllerSettings) {
        super(parent, title + " settings", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.controllerSettings = controllerSettings;
        selectedDrive = drives.keySet().iterator().next();
        drives.forEach((name, drive) -> edits.put(name, new DriveEdit(drive)));
        imagePath = gui.textField("", 38);
        imagePath.setFont(FONT_MONOSPACED);
        mountButton = gui.button("");
        unmountAll = gui.button("Unmount all");
        tabs = new JTabbedPane();
        geometry = new JComboBox<>(DiskGeometry.values());
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JButton browse = gui.button("Browse…");
        JButton done = gui.button("Close");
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
        done.addActionListener(event -> dispose());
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

        JPanel content = gui.panel("insets 0, fill, wrap", "[grow]", "[grow][]");
        JPanel routing = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        controllerSettings.addRows(gui, routing);
        routing.add(gui.label("Reopen the computer to apply controller settings."), "span, gaptop 8");
        tabs.addTab("Drive settings", media);
        tabs.addTab("Connection with CPU", routing);
        content.add(tabs, "grow, wmin 600");
        JPanel actions = gui.panel("insets 0 12 12 12, fillx", "[grow][]", "");
        actions.add(done, "align right");
        actions.add(save);
        content.add(actions, "growx");
        selectDrive(selectedDrive);
        return content;
    }

    private JPanel createDriveSelection() {
        JPanel selection = gui.panel("insets 0, fillx", "[grow]", "");
        ButtonGroup buttons = new ButtonGroup();
        edits.forEach((name, edit) -> {
            JToggleButton button = new JToggleButton(name);
            buttons.add(button);
            edit.button = button;
            button.addActionListener(event -> {
                rememberEdits();
                selectDrive(name);
            });
            selection.add(button, "sg drives, growx");
        });
        return selection;
    }

    private void rememberEdits() {
        DriveEdit edit = edits.get(selectedDrive);
        edit.path = imagePath.getText().trim();
        edit.geometry = (DiskGeometry) geometry.getSelectedItem();
        edit.readOnly = readOnly.isSelected();
    }

    private void selectDrive(String name) {
        selectedDrive = name;
        DriveEdit edit = edits.get(name);
        imagePath.setText(edit.path);
        imagePath.setCaretPosition(0);
        geometry.setSelectedItem(edit.geometry);
        readOnly.setSelected(edit.readOnly);
        edit.button.setSelected(true);
        updateMountButton();
        unmountAll.setEnabled(edits.values().stream().anyMatch(d -> d.drive.isMounted()));
        for (DriveEdit driveEdit : edits.values()) {
            driveEdit.button.setIcon(driveEdit.drive.isMounted() ? MOUNTED_DISK : EMPTY_DISK);
        }
    }

    private void updateMountButton() {
        boolean mounted = edits.get(selectedDrive).drive.isMounted();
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
        DriveEdit edit = edits.get(selectedDrive);
        boolean mounted = edit.drive.isMounted();
        if (mounted || !edit.path.isEmpty()) {
            apply(selectedDrive, mounted ? "" : edit.path, edit.geometry, edit.readOnly);
        } else {
            imagePath.requestFocusInWindow();
        }
        selectDrive(selectedDrive);
    }

    private void unmountAll() {
        rememberEdits();
        for (Map.Entry<String, DriveEdit> entry : edits.entrySet()) {
            DriveEdit edit = entry.getValue();
            if (edit.drive.isMounted() && !apply(entry.getKey(), "", edit.drive.geometry(), edit.drive.isReadOnly())) {
                return;
            }
            edit.path = "";
        }
        selectDrive(selectedDrive);
    }

    private void save() {
        if (!controllerSettings.commitEdits(getTitle())) {
            tabs.setSelectedIndex(1);
            return;
        }
        rememberEdits();
        for (Map.Entry<String, DriveEdit> entry : edits.entrySet()) {
            DriveEdit edit = entry.getValue();
            if (edit.isChanged() && !apply(entry.getKey(), edit.path, edit.geometry, edit.readOnly)) return;
        }
        controllerSettings.save();
        dispose();
    }

    private boolean apply(String name, String path, DiskGeometry diskGeometry, boolean protect) {
        DriveEdit edit = edits.get(name);
        try {
            edit.drive.selectMedia(path.isEmpty() ? null : Path.of(path), diskGeometry, protect);
            edit.path = edit.drive.mountedImage();
            return true;
        } catch (IOException | RuntimeException error) {
            tabs.setSelectedIndex(0);
            selectDrive(name);
            dialogs.showError("Could not change image for " + name + "\n" + error.getMessage(), "Mount image");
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

        private DriveEdit(DiskDrive drive) {
            this.drive = drive;
            path = drive.mountedImage();
            geometry = drive.geometry();
            readOnly = drive.isReadOnly();
        }

        private boolean isChanged() {
            return !path.equals(drive.mountedImage()) || geometry != drive.geometry() || readOnly != drive.isReadOnly();
        }
    }
}
