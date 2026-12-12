/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles.FileEntry;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles.Target;

import javax.swing.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;

final class CpmFileBrowser {
    private final CpmDiskFiles files;
    private final DefaultListModel<FileEntry> entries = new DefaultListModel<>();
    private final JList<FileEntry> list = new JList<>(entries);
    private final JPanel panel;
    private final JLabel status;
    private final JButton refreshButton;
    private final JButton delete;
    private int driveIndex;
    private Target target;
    private long request;
    private boolean deleting;

    CpmFileBrowser(CpmDiskFiles files, GUI gui) {
        this.files = files;
        list.setVisibleRowCount(5);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("CP/M files by user area");
        status = gui.label("");
        refreshButton = gui.button("Refresh");
        refreshButton.addActionListener(event -> refresh(null));
        delete = gui.button("Delete selected file");
        delete.addActionListener(event -> delete());
        list.addListSelectionListener(event -> updateButtons());
        panel = gui.section("CP/M files", "insets dialog, fill", "[grow,fill][][]", "[][grow,fill]");
        panel.add(status, "growx");
        panel.add(refreshButton);
        panel.add(delete, "wrap");
        panel.add(gui.scrollPane(list), "grow, span");
        updateButtons();
    }

    JPanel getPanel() {
        return panel;
    }

    void selectDrive(int index) {
        driveIndex = index;
        refresh(null);
    }

    private void refresh(String success) {
        long current = ++request;
        target = files.mounted(driveIndex).orElse(null);
        entries.clear();
        updateButtons();
        if (target == null) {
            status.setText("No mounted image");
            return;
        }
        if (target.image.format == null || !CpmDiskFiles.SUPPORTED_FORMATS.contains(target.image.format)) {
            status.setText("Select a supported CP/M format for " + target);
            return;
        }
        status.setText("Reading " + target + "…");
        Target mounted = target;
        CompletableFuture.supplyAsync(() -> {
            try {
                return files.list(mounted);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure.getMessage(), failure);
            }
        }).whenComplete((content, failure) -> SwingUtilities.invokeLater(() -> {
            if (request != current) return;
            if (failure != null) {
                status.setText(CpmDiskFiles.errorMessage(failure));
                return;
            }
            entries.addAll(content);
            String result = content.isEmpty() ? "No files on " + mounted : mounted.toString();
            if (mounted.image.readOnly) result += " (write-protected)";
            status.setText(success == null ? result : success);
        }));
    }

    private void updateButtons() {
        refreshButton.setEnabled(!deleting && target != null);
        delete.setEnabled(!deleting && target != null && !target.image.readOnly && !list.isSelectionEmpty());
    }

    private void delete() {
        FileEntry selected = list.getSelectedValue();
        if (selected == null || deleting || target == null) return;
        long current = request;
        deleting = true;
        updateButtons();
        status.setText("Deleting " + selected.name + "…");
        files.delete(target, selected).whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            deleting = false;
            if (request != current) {
                updateButtons();
                return;
            }
            if (failure == null) {
                refresh("Deleted " + selected.name + " from user area " + selected.user);
            } else {
                status.setText(CpmDiskFiles.errorMessage(failure));
                updateButtons();
            }
        }));
    }
}
