/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

final class DriveDialog extends DialogBase {
    static final FileType TRD_IMAGE = new FileType("TRD images", "trd");

    private final GUI gui;
    private final Dialogs dialogs;
    private final BetaController controller;
    private final JTextField image;
    private final JLabel status;
    private final JButton eject;

    DriveDialog(JFrame parent, GUI gui, Dialogs dialogs, BetaController controller) {
        super(parent, "Beta 128 Disk", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.controller = controller;
        image = gui.textField("", 38);
        status = gui.label("");
        eject = gui.button("Eject");
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        image.setEditable(false);

        JPanel panel = gui.panel("insets dialog, fillx", "[grow, fill]", "");
        JPanel drive = gui.section("Drive A", "insets dialog, fillx, wrap 3", "[][grow,fill][]", "");
        JLabel imageLabel = gui.label("Disk image");
        imageLabel.setLabelFor(image);
        drive.add(imageLabel);
        drive.add(image, "span 2");
        drive.add(gui.label("Status"));
        drive.add(status, "span 2");

        JButton mount = gui.button("Mount…");
        mount.addActionListener(event -> dialogs.chooseFile("Mount a TRD image", "Mount",
                        controller.mountedPath().map(Path::getParent).orElse(null), false, List.of(TRD_IMAGE))
                .ifPresent(path -> changeDisk(() -> controller.mount(path))));
        eject.addActionListener(event -> changeDisk(controller::eject));
        drive.add(mount, "span 3, split 2, align right");
        drive.add(eject);
        panel.add(drive);
        refresh();
        return panel;
    }

    private void changeDisk(DiskChange operation) {
        try {
            operation.apply();
        } catch (IOException error) {
            dialogs.showError(error.getMessage(), getTitle());
        } finally {
            refresh();
        }
    }

    private void refresh() {
        Optional<Path> mounted = controller.mountedPath();
        image.setText(mounted.map(Path::getFileName).map(Path::toString).orElse(""));
        image.setToolTipText(mounted.map(Path::toString).orElse(null));
        image.setCaretPosition(0);
        status.setText(controller.driveStatus());
        eject.setEnabled(mounted.isPresent());
    }

    private interface DiskChange {
        void apply() throws IOException;
    }
}
