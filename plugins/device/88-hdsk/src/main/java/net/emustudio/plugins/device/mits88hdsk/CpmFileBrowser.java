/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

final class CpmFileBrowser {
    private static final String ICONS = "/net/emustudio/plugins/device/mits88hdsk/icons/";
    private final HdskCpmFiles files;
    private final Dialogs dialogs;
    private final JPanel panel;
    private final JComboBox<String> format;
    private final JLabel status;
    private final DefaultListModel<HdskCpmFiles.Entry> entries = new DefaultListModel<>();
    private final JList<HdskCpmFiles.Entry> list = new JList<>(entries);
    private final Action refresh = action("Refresh CP/M files", "cpm-refresh.png", this::refresh);
    private final Action download = action("Download selected files", "cpm-download.png", this::download);
    private final Action upload = action("Upload files from host", "cpm-upload.png", this::upload);
    private final Action delete = action("Delete selected files", "cpm-delete.png", this::delete);
    private HdskCpmFiles.Image image;
    private int drive;
    private long revision;
    private boolean transferring;

    CpmFileBrowser(HdskCpmFiles files, Dialogs dialogs, GUI gui) {
        this.files = files;
        this.dialogs = dialogs;
        this.format = new JComboBox<>(new String[]{"Select CP/M format", files.format().id});
        this.status = gui.label("Select the format of the mounted CP/M image.");
        this.panel = gui.section("CP/M files", "insets dialog, fill", "[][grow]", "[][][grow]");
        JToolBar toolbar = gui.toolBar();
        for (Action action : List.of(refresh, download, upload, delete)) toolbar.add(gui.toolbarButton(action));
        list.setVisibleRowCount(6);
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.getAccessibleContext().setAccessibleName("CP/M files by user area");
        list.addListSelectionListener(event -> updateActions());
        format.getAccessibleContext().setAccessibleName("CP/M format");
        format.addActionListener(event -> refresh());
        panel.add(format);
        panel.add(toolbar, "align right, wrap");
        panel.add(status, "span, growx, wrap");
        panel.add(gui.scrollPane(list), "span, grow");
        updateActions();
    }

    private static String directoryStatus(HdskCpmFiles.Image selected, boolean empty) {
        String text = empty ? "No files on " + selected.path.getFileName() : selected.path.getFileName().toString();
        return selected.readOnly ? text + " (read-only)" : text;
    }

    private static Action action(String name, String icon, Runnable run) {
        AbstractAction action = new AbstractAction(name, GUI.loadIcon(ICONS + icon, CpmFileBrowser.class)) {
            @Override
            public void actionPerformed(ActionEvent event) {
                run.run();
            }
        };
        action.putValue(Action.SHORT_DESCRIPTION, name);
        return action;
    }

    private static <T> CompletableFuture<T> background(IOOperation<T> operation) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return operation.run();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    JPanel panel() {
        return panel;
    }

    void selectDrive(int drive) {
        this.drive = drive;
        refresh();
    }

    private void refresh() {
        refresh(null);
    }

    private void refresh(String success) {
        long request = ++revision;
        image = null;
        entries.clear();
        updateActions();
        if (format.getSelectedIndex() != 1) {
            status.setText("Select the format of the mounted CP/M image.");
            return;
        }
        HdskCpmFiles.Image selected = files.mounted(drive);
        if (selected == null) {
            status.setText("Mount a disk image with the selected format's geometry.");
            return;
        }
        status.setText("Reading CP/M directory…");
        background(() -> files.list(selected)).whenComplete((content, failure) -> SwingUtilities.invokeLater(() -> {
            if (request != revision) return;
            if (failure == null) {
                image = selected;
                entries.addAll(content);
                status.setText(success != null ? success : directoryStatus(selected, content.isEmpty()));
            } else {
                status.setText(HdskCpmFiles.errorMessage(failure));
            }
            updateActions();
        }));
    }

    private void updateActions() {
        boolean selected = !list.isSelectionEmpty();
        boolean available = !transferring && image != null;
        refresh.setEnabled(!transferring && format.getSelectedIndex() == 1);
        download.setEnabled(available && selected);
        upload.setEnabled(available && !image.readOnly);
        delete.setEnabled(available && !image.readOnly && selected);
    }

    private void upload() {
        HdskCpmFiles.Image target = image;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Upload files from host");
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showDialog(panel, "Upload") != JFileChooser.APPROVE_OPTION) return;
        List<Path> paths = Arrays.stream(chooser.getSelectedFiles()).map(File::toPath).collect(Collectors.toList());
        if (!paths.isEmpty()) transfer(() -> files.upload(target, paths), "Uploaded " + paths.size() + " file(s)");
    }

    private void download() {
        HdskCpmFiles.Image target = image;
        List<HdskCpmFiles.Entry> selection = list.getSelectedValuesList();
        dialogs.chooseDirectory("Download selected files", "Download", null).ifPresent(directory ->
                transfer(() -> background(() -> {
                    files.download(target, selection, directory);
                    return null;
                }), "Downloaded " + selection.size() + " file(s)"));
    }

    private void delete() {
        HdskCpmFiles.Image target = image;
        List<HdskCpmFiles.Entry> selection = list.getSelectedValuesList();
        if (dialogs.ask("Delete " + selection.size() + " selected file(s) from " + target.path.getFileName() + "?",
                "Delete CP/M files", Dialogs.Answer.YES, Dialogs.Answer.NO) == Dialogs.Answer.YES) {
            transfer(() -> files.delete(target, selection), "Deleted " + selection.size() + " file(s)");
        }
    }

    private void transfer(Supplier<CompletableFuture<Void>> operation, String success) {
        long request = revision;
        transferring = true;
        status.setText("Working…");
        updateActions();
        operation.get().whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            transferring = false;
            if (request != revision) {
                if (failure != null) dialogs.showError(HdskCpmFiles.errorMessage(failure), "CP/M files");
            } else if (failure == null) {
                refresh(success);
            } else {
                status.setText(HdskCpmFiles.errorMessage(failure));
            }
            updateActions();
        }));
    }

    private interface IOOperation<T> {
        T run() throws IOException;
    }
}
