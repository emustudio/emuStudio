/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.plugins.device.mits88floppy.CpmFiles;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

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

    private final FloppySettings settings;
    private final CpmFormatCatalog catalog;
    private final Dialogs dialogs;
    private final Label info;
    private final ListBox<CpmFiles.Entry> files;
    private final Button upload;
    private final Button download;
    private final Button delete;

    private Drive drive;
    private Path directory; // of the last host file

    CpmFilesSection(Section section, Dialogs dialogs, FloppySettings settings, CpmFormatCatalog catalog, Drive drive) {
        this.settings = Objects.requireNonNull(settings);
        this.catalog = Objects.requireNonNull(catalog);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.drive = Objects.requireNonNull(drive);

        info = section.label("");
        files = section.listBox(List.<CpmFiles.Entry>of());
        files.format(entry -> "User " + entry.getUser() + "   " + entry.getName()).onSelect(entry -> updateButtons()).grow();
        Panel buttons = section.row();
        upload = buttons.button("Upload...", this::upload)
                .icon(CpmFilesSection.class.getResource("icons/cpm-upload.svg"))
                .tooltip("Copy a host file to the disk, for the user 0");
        download = buttons.button("Download...", this::download)
                .icon(CpmFilesSection.class.getResource("icons/cpm-download.svg"))
                .tooltip("Copy the selected file to the host");
        delete = buttons.button("Delete", this::delete)
                .icon(CpmFilesSection.class.getResource("icons/cpm-delete.svg"))
                .tooltip("Delete the selected file from the disk");
        buttons.button("Refresh", this::refresh)
                .icon(CpmFilesSection.class.getResource("icons/cpm-refresh.svg"))
                .tooltip("Read the files again. The list does not follow changes made by the computer.");
    }

    void show(Drive drive) {
        this.drive = Objects.requireNonNull(drive);
        refresh();
    }

    Optional<CpmFormat> getFormat() {
        return catalog.find(settings.getCpmFormat(drive.getIndex()), drive.getSectorSize(), drive.getSectorsPerTrack());
    }

    private void refresh() {
        String name = "Drive " + drive.getLetter();
        List<CpmFiles.Entry> entries = List.of();
        Optional<CpmFormat> format = getFormat();
        boolean readable = false;
        String text;
        String cause = "";
        if (!drive.isMounted()) {
            text = name + " has no image";
        } else if (format.isEmpty()) {
            text = name + " has no known CP/M format; select one in the column \"CP/M format\"";
        } else {
            try {
                entries = new CpmFiles(drive, format.get()).list();
                text = name + ", format " + format.get().id + ": " + entries.size() + (entries.size() == 1 ? " file" : " files")
                        + (drive.isReadOnly() ? ", read-only" : "");
                readable = true;
            } catch (IOException | IllegalArgumentException e) {
                boolean automatic = settings.getCpmFormat(drive.getIndex()).isEmpty();
                text = name + " cannot be read in the " + (automatic ? "automatic" : "selected") + " CP/M format "
                        + format.get().id + "; select another one in the column \"CP/M format\"";
                cause = String.valueOf(e.getMessage());
            }
        }
        info.text(text).tooltip(cause);
        files.items(entries);
        upload.enabled(readable && !drive.isReadOnly());
        updateButtons();
    }

    private void updateButtons() {
        boolean selected = files.getSelected().isPresent();
        download.enabled(selected);
        delete.enabled(selected && !drive.isReadOnly());
    }

    private void upload() {
        dialogs.openFile("Upload a file to drive " + drive.getLetter(), directory, List.of()).ifPresent(file -> {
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
        getFormat().ifPresent(format -> {
            try {
                action.run(new CpmFiles(drive, format));
            } catch (IOException | IllegalArgumentException e) {
                dialogs.showError(errorMessage + ": " + e.getMessage(), TITLE);
            }
        });
        refresh();
    }

    private interface FilesAction {
        void run(CpmFiles files) throws IOException;
    }
}
