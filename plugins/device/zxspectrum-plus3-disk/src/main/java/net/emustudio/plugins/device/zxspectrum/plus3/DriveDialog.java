/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.Timer;
import java.io.IOException;

final class DriveDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final FloppyController controller;
    private final Timer refresh = new Timer(150, event -> updateStatus());
    private final JTextField imagePath;
    private final JLabel mediaStatus;
    private final JLabel driveStatus;
    private final JButton eject;

    DriveDialog(JFrame parent, String title, GUI gui, Dialogs dialogs, FloppyController controller) {
        super(parent, title, false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.controller = controller;
        imagePath = gui.textField("", 35);
        imagePath.setEditable(false);
        mediaStatus = gui.label(" ");
        driveStatus = gui.label(" ");
        eject = gui.button("Eject");
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JLabel pathLabel = gui.label("Mounted disk image");
        pathLabel.setLabelFor(imagePath);
        JButton mount = gui.button("Mount…");
        mount.addActionListener(event -> mount());
        eject.addActionListener(event -> {
            controller.mount(null);
            updateStatus();
        });
        JPanel drive = gui.section("Drive A", "insets dialog, fillx, wrap 2", "[][grow]", "");
        drive.add(pathLabel);
        drive.add(imagePath, "growx");
        drive.add(mediaStatus, "skip 1, growx");
        drive.add(driveStatus, "skip 1, growx");
        drive.add(mount, "skip 1, split 2");
        drive.add(eject);

        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        JPanel panel = gui.panel("insets dialog, fillx, wrap", "[grow]", "");
        panel.add(drive, "growx");
        panel.add(close, "align right");
        updateStatus();
        return panel;
    }

    private void mount() {
        DskImage mounted = controller.status().image;
        DeviceImpl.chooseImage(dialogs, "Mount", mounted == null ? "" : mounted.path.toString()).ifPresent(path -> {
            try {
                controller.mount(DskImage.open(path));
                updateStatus();
            } catch (IOException error) {
                dialogs.showError(error.getMessage(), "Cannot mount disk image");
            }
        });
    }

    private void updateStatus() {
        FloppyController.DriveStatus status = controller.status();
        DskImage image = status.image;
        String fileName = image == null ? "No disk image mounted" : image.path.getFileName().toString();
        if (!imagePath.getText().equals(fileName)) {
            imagePath.setText(fileName);
            imagePath.setCaretPosition(0);
        }
        imagePath.setToolTipText(image == null ? null : image.path.toAbsolutePath().normalize().toString());
        mediaStatus.setText(image == null ? " " : (image.extended ? "Extended DSK" : "Standard DSK")
                + " · Write-protected");
        driveStatus.setText((status.motor ? "Motor on" : "Motor off") + " · Cylinder " + status.cylinder);
        eject.setEnabled(image != null);
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            updateStatus();
            refresh.start();
        } else {
            refresh.stop();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        refresh.stop();
        super.dispose();
    }
}
