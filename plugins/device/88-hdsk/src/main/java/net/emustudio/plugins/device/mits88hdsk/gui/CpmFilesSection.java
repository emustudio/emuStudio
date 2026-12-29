/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.device.mits88hdsk.CpmFiles;
import net.emustudio.plugins.device.mits88hdsk.DriveController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * List of CP/M files on the image in the selected drive. It is used only from the UI thread.
 */
final class CpmFilesSection {
    private static final String TITLE = "CP/M files";
    private static final int LONGEST_LINE = 60;

    private final DriveController controller;
    private final Dialogs dialogs;
    private final Label title;
    private final Label info;
    private final ListBox<CpmFiles.Entry> files;
    private final Button upload;
    private final Button download;
    private final Button delete;
    private final Button refresh;

    private int drive;
    private Path directory; // of the last host file

    CpmFilesSection(Panel panel, Dialogs dialogs, DriveController controller) {
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);

        title = panel.label(TITLE).style(Style.BOLD);
        info = panel.label("").wrap(LONGEST_LINE).visible(false);
        files = panel.listBox(List.<CpmFiles.Entry>of());
        files.format(entry -> "User " + entry.getUser() + "   " + entry.getName()).onSelect(entry -> updateButtons()).grow();
        Panel buttons = panel.row();
        upload = buttons.button("Upload...", this::upload)
                .icon(CpmFilesSection.class.getResource("icons/cpm-upload.svg"))
                .tooltip("Copy a host file to the disk, for the user 0");
        download = buttons.button("Download...", this::download)
                .icon(CpmFilesSection.class.getResource("icons/cpm-download.svg"))
                .tooltip("Copy the selected file to the host");
        delete = buttons.button("Delete", this::delete)
                .icon(CpmFilesSection.class.getResource("icons/cpm-delete.svg"))
                .tooltip("Delete the selected file from the disk");
        refresh = buttons.button("Refresh", this::refresh)
                .icon(CpmFilesSection.class.getResource("icons/cpm-refresh.svg"))
                .tooltip("Read the files again. The list does not follow changes made by the computer.");
    }

    void show(int drive) {
        this.drive = drive;
        refresh();
    }

    private void refresh() {
        List<CpmFiles.Entry> entries = List.of();
        String text = "";
        boolean readable = false;
        Optional<Path> image = controller.getImage(drive);
        if (image.isEmpty()) {
            text = "No image. Mount one, or create a new image.";
        } else {
            try {
                entries = new CpmFiles(controller, drive, image.get()).list();
                readable = true;
            } catch (IOException | IllegalArgumentException e) {
                text = "The image cannot be read as a CP/M disk: " + ErrorText.of(e);
            }
        }
        title.text(readable ? TITLE + " (" + entries.size() + ")" : TITLE);
        info.text(text).visible(!text.isEmpty());
        files.items(entries);
        refresh.enabled(image.isPresent());
        upload.enabled(readable && !controller.isReadOnly(drive));
        updateButtons();
    }

    private void updateButtons() {
        boolean selected = files.getSelected().isPresent();
        download.enabled(selected);
        delete.enabled(selected && !controller.isReadOnly(drive));
    }

    private void upload() {
        dialogs.openFile("Upload a file to drive " + controller.getDriveName(drive), directory, List.of()).ifPresent(file -> {
            directory = file.toAbsolutePath().getParent();
            change("Cannot upload " + file, cpm -> cpm.upload(file));
        });
    }

    private void download() {
        files.getSelected().ifPresent(entry ->
                dialogs.chooseDirectory("Download " + entry.getName() + " to a directory", directory).ifPresent(target -> {
                    directory = target;
                    change("Cannot download " + entry.getName(), cpm -> cpm.download(entry, target.resolve(entry.getName())));
                }));
    }

    private void delete() {
        files.getSelected().ifPresent(entry -> {
            if (dialogs.ask("Do you want to delete the file " + entry.getName() + " of user " + entry.getUser() + "?", TITLE)
                    == Dialogs.Answer.YES) {
                change("Cannot delete " + entry.getName(), cpm -> cpm.delete(entry));
            }
        });
    }

    private void change(String errorMessage, FilesAction action) {
        controller.getImage(drive).ifPresent(image -> {
            try {
                action.run(new CpmFiles(controller, drive, image));
            } catch (IOException | IllegalArgumentException e) {
                dialogs.showError(errorMessage + ": " + ErrorText.of(e), TITLE);
            }
        });
        refresh();
    }

    private interface FilesAction {
        void run(CpmFiles files) throws IOException;
    }
}
