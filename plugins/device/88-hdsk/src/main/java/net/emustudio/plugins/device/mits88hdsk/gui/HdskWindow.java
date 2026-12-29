/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88hdsk.CpmFiles;
import net.emustudio.plugins.device.mits88hdsk.DriveController;
import net.emustudio.plugins.device.mits88hdsk.HdskSettings;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Window of the device: drives with their images, and CP/M files on the image of the selected drive.
 */
public final class HdskWindow {
    private static final String TITLE = "Hard disks";
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk", "img"));

    private final DriveController controller;
    private final HdskSettings settings;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;
    private final Section disk;
    private final Toggle readOnly;
    private final Label activity;
    private final Label filesInfo;
    private final ListBox<CpmFiles.Entry> files;
    private final Button upload;
    private final Button download;
    private final Button delete;
    private final Button refresh;

    // UI thread only
    private int drive;
    private Path directory;

    public HdskWindow(GUI gui, Dialogs dialogs, String title, DriveController controller, HdskSettings settings) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", () -> mount(drive))
                .icon(HdskWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a disk image to the selected drive (or double-click the drive)");
        toolbar.button("Unmount", this::unmount)
                .icon(HdskWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the image from the selected drive");
        toolbar.button("New image...", () -> create(controller::createImage))
                .icon(HdskWindow.class.getResource("icons/new-blank-disk.svg"))
                .tooltip("Create an empty image and mount it to the selected drive");
        toolbar.button("New CP/M image...", () -> create(image -> DriveIO.format(image, controller.getCpmFormat())))
                .icon(HdskWindow.class.getResource("icons/new-disk.svg"))
                .tooltip("Create an image with an empty CP/M file system and mount it to the selected drive");

        Split split = window.splitColumn();
        split.ratio(0.5);
        Panel drives = split.first();
        TableModel model = controller.isGeometryEditable()
                ? new DriveTableModel(controller, settings) : new PlatterTableModel(controller);
        table = drives.table(model).wholeRows().grow();
        table.onSelect((row, column) -> selectDrive(row));
        table.onOpen((row, column) -> {
            if (!controller.isGeometryEditable() || column < 2) {
                mount(row);
            }
        });
        if (!controller.isGeometryEditable()) {
            drives.label(String.format("Every disk: 2 sides, %d tracks, %d sectors of %d bytes (5 MB)",
                    controller.getTracks(0), controller.getSectorsPerTrack(0), controller.getSectorSize(0))).style(Style.MUTED);
        }

        disk = split.second().section("").grow();
        readOnly = disk.toggle("Write protection").onChange(this::setReadOnly);
        filesInfo = disk.label("").style(Style.MUTED);
        files = disk.listBox(List.<CpmFiles.Entry>of());
        files.format(entry -> "User " + entry.getUser() + "   " + entry.getName()).onSelect(entry -> updateButtons()).grow();
        Panel buttons = disk.row();
        upload = buttons.button("Upload...", this::upload)
                .icon(HdskWindow.class.getResource("icons/cpm-upload.svg"))
                .tooltip("Copy a host file to the disk, for the user 0");
        download = buttons.button("Download...", this::download)
                .icon(HdskWindow.class.getResource("icons/cpm-download.svg"))
                .tooltip("Copy the selected file to the host");
        delete = buttons.button("Delete", this::delete)
                .icon(HdskWindow.class.getResource("icons/cpm-delete.svg"))
                .tooltip("Delete the selected file from the disk");
        refresh = buttons.button("Refresh", this::refreshFiles)
                .icon(HdskWindow.class.getResource("icons/cpm-refresh.svg"))
                .tooltip("Read the files again. The list does not follow changes made by the computer.");
        activity = window.label(getActivity()).style(Style.MUTED);

        controller.setChangeListener(this::update);
    }

    public void show() {
        selectDrive(drive); // before the window computes its size
        window.show();
        update();
    }

    private void update() {
        if (window.isOpen()) {
            table.update();
            activity.text(getActivity());
        }
    }

    private String getActivity() {
        return "Last operation: " + controller.getActivity();
    }

    private void selectDrive(int row) {
        if (row >= 0) {
            drive = row;
            disk.title("Drive " + controller.getDriveName(drive));
            readOnly.on(controller.isReadOnly(drive)).enabled(controller.getImage(drive).isPresent());
            refreshFiles();
        }
    }

    private void refreshFiles() {
        List<CpmFiles.Entry> entries = List.of();
        String info = "No image. Mount one, or create a new image.";
        Optional<Path> image = controller.getImage(drive);
        boolean readable = false;
        if (image.isPresent()) {
            try {
                entries = new CpmFiles(controller, drive, image.get()).list();
                info = "CP/M files: " + entries.size();
                readable = true;
            } catch (IOException | IllegalArgumentException e) {
                info = "The image cannot be read as a CP/M disk: " + e.getMessage();
            }
        }
        filesInfo.text(info);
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

    private void mount(int row) {
        dialogs.openFile("Mount disk image to drive " + controller.getDriveName(row), getDirectory(row), IMAGE_TYPES)
                .ifPresent(image -> attach(row, image));
    }

    private void unmount() {
        if (run("Cannot unmount the image", () -> controller.detach(drive))) {
            settings.saveImage(controller, drive);
        }
        selectDrive(drive);
    }

    private void create(ImageAction action) {
        int row = drive;
        dialogs.saveFile("New disk image", getDirectory(row), IMAGE_TYPES).ifPresent(image -> {
            directory = image.toAbsolutePath().getParent();
            if (run("Cannot create " + image, () -> action.run(image))) {
                attach(row, image);
            }
        });
    }

    private void attach(int row, Path image) {
        directory = image.toAbsolutePath().getParent();
        if (run("Cannot mount " + image, () -> controller.attach(row, image, false))) {
            settings.saveImage(controller, row);
        }
        selectDrive(row);
    }

    private void setReadOnly(boolean on) {
        controller.getImage(drive).ifPresent(image -> {
            if (run("Cannot mount " + image, () -> controller.attach(drive, image, on))) {
                settings.saveReadOnly(controller, drive);
            }
        });
        selectDrive(drive);
    }

    private void upload() {
        dialogs.openFile("Upload a file to drive " + controller.getDriveName(drive), directory, List.of())
                .ifPresent(file -> changeFiles("Cannot upload " + file, cpm -> cpm.upload(file)));
    }

    private void download() {
        files.getSelected().ifPresent(entry ->
                dialogs.chooseDirectory("Download " + entry.getName() + " to a directory", directory)
                        .ifPresent(target -> changeFiles("Cannot download " + entry.getName(),
                                cpm -> cpm.download(entry, target.resolve(entry.getName())))));
    }

    private void delete() {
        files.getSelected().ifPresent(entry -> {
            if (dialogs.ask("Do you want to delete the file " + entry.getName() + " of user " + entry.getUser() + "?", TITLE)
                    == Dialogs.Answer.YES) {
                changeFiles("Cannot delete " + entry.getName(), cpm -> cpm.delete(entry));
            }
        });
    }

    private void changeFiles(String errorMessage, FilesAction action) {
        controller.getImage(drive).ifPresent(image ->
                run(errorMessage, () -> action.run(new CpmFiles(controller, drive, image))));
        refreshFiles();
    }

    private Path getDirectory(int row) {
        return controller.getImage(row).map(Path::toAbsolutePath).map(Path::getParent).orElse(directory);
    }

    private boolean run(String errorMessage, Action action) {
        try {
            action.run();
            return true;
        } catch (FileAlreadyExistsException e) {
            dialogs.showError(errorMessage + ": the file already exists", TITLE);
            return false;
        } catch (IOException | IllegalArgumentException e) {
            dialogs.showError(errorMessage + ": " + e.getMessage(), TITLE);
            return false;
        }
    }

    private interface Action {
        void run() throws IOException;
    }

    private interface ImageAction {
        void run(Path image) throws IOException;
    }

    private interface FilesAction {
        void run(CpmFiles files) throws IOException;
    }
}
