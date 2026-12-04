/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.gui;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

/** Mount controls for one PC drive, using the same picker as 88-DCDD. */
public final class SettingsDialog extends DialogBase {
    /** Applies a media change and persists the drive settings. */
    @FunctionalInterface
    public interface MediaSelection {
        /**
         * Select a new disk image and geometry.
         * @param image image to mount, or null to unmount
         * @param geometry selected raw image layout
         * @param readOnly true to write-protect the media
         * @throws IOException if the image cannot be opened
         */
        void select(Path image, DiskGeometry geometry, boolean readOnly) throws IOException;
    }

    private final GUI gui;
    private final Dialogs dialogs;
    private final DiskContext drive;
    private final MediaSelection mediaSelection;
    private final JTextField imagePath;
    private final JComboBox<DiskGeometry> geometry;
    private final JCheckBox readOnly = new JCheckBox("Write-protect image");
    private final JLabel mounted;
    private final JButton mountButton;

    /**
     * Create the settings dialog for an attached drive.
     * @param parent application window
     * @param gui emuStudio component factory
     * @param dialogs emuStudio file picker and messages
     * @param drive attached drive context
     * @param floppy true for floppy layouts, false for fixed-disk layouts
     * @param mediaSelection callback that applies image changes
     */
    public SettingsDialog(JFrame parent, GUI gui, Dialogs dialogs, DiskContext drive,
                          boolean floppy, MediaSelection mediaSelection) {
        super(parent, floppy ? "PC floppy drive settings" : "PC fixed disk settings", true);
        this.gui = gui;
        this.dialogs = dialogs;
        this.drive = drive;
        this.mediaSelection = mediaSelection;
        imagePath = gui.textField(drive.mountedImage(), 32);
        mounted = gui.labelBold("");
        mountButton = gui.button("");
        geometry = new JComboBox<>(DiskGeometry.layouts(floppy).toArray(new DiskGeometry[0]));
        geometry.setSelectedItem(DiskGeometry.find(floppy, drive.sectors()).orElseThrow());
        readOnly.setSelected(drive.isReadOnly());
        updateMountState();
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JButton browse = gui.button("Browse…");
        JButton done = gui.button("Close");
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        JPanel content = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        content.add(gui.label("Drive status"));
        content.add(mounted, "span 2, wrap");
        content.add(label("Disk image", imagePath));
        content.add(imagePath, "growx");
        content.add(browse);
        content.add(label("Disk size", geometry));
        content.add(geometry, "span 2, wrap");
        content.add(readOnly, "skip 1, span 2, wrap");
        content.add(gui.label("Reset the computer after changing disk size."), "span, gaptop 8, wrap");
        content.add(mountButton, "span, split 3, align right, gaptop 8");
        content.add(done);
        content.add(save);

        browse.addActionListener(event -> browse());
        mountButton.addActionListener(event -> {
            if (drive.isMounted()) apply("");
            else if (!imagePath.getText().isBlank()) apply(imagePath.getText().trim());
            else imagePath.requestFocusInWindow();
        });
        done.addActionListener(event -> dispose());
        save.addActionListener(event -> {
            String filename = imagePath.getText().trim();
            if (apply(filename)) dispose();
        });
        getRootPane().setDefaultButton(save);
        return content;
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

    private boolean apply(String image) {
        try {
            mediaSelection.select(image.isEmpty() ? null : Path.of(image), (DiskGeometry) geometry.getSelectedItem(),
                    readOnly.isSelected());
            imagePath.setText(drive.mountedImage());
            updateMountState();
            return true;
        } catch (IOException | RuntimeException error) {
            dialogs.showError("Could not change disk image: " + error.getMessage(), "Mount image");
            imagePath.requestFocusInWindow();
            updateMountState();
            return false;
        }
    }

    private void updateMountState() {
        boolean present = drive.isMounted();
        mountButton.setText(present ? "Unmount" : "Mount");
        mounted.setText(present ? "Image mounted" : "No image mounted");
    }

    private JLabel label(String text, JComponent field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        return label;
    }
}
