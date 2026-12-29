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
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88hdsk.DriveController;
import net.emustudio.plugins.device.mits88hdsk.HdskSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Window of the device: drives with their images, and next to them geometry and CP/M files of the selected drive.
 */
public final class HdskWindow {
    private static final String TITLE = "Hard disks";
    private static final int GROUP_GAP = 18;
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk", "img"));

    private final DriveController controller;
    private final HdskSettings settings;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;
    private final Button unmount;
    private final List<DriveDetails> driveDetails = new ArrayList<>();
    private final CpmFilesSection cpmFiles;
    private final Label activity;

    private volatile int selectedDrive; // changed only on the UI thread
    private Path directory; // of the last image; UI thread only

    public HdskWindow(GUI gui, Dialogs dialogs, String title, DriveController controller, HdskSettings settings) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", () -> mount(selectedDrive))
                .icon(HdskWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a disk image to the selected drive (or double-click the drive)");
        unmount = toolbar.button("Unmount", this::unmount)
                .icon(HdskWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the image from the selected drive");
        toolbar.button("New image...", () -> create(controller::createImage))
                .icon(HdskWindow.class.getResource("icons/new-blank-disk.svg"))
                .tooltip("Create an empty image and mount it to the selected drive");
        toolbar.button("New CP/M image...", () -> create(image -> DriveIO.format(image, controller.getCpmFormat())))
                .icon(HdskWindow.class.getResource("icons/new-disk.svg"))
                .tooltip("Create an image with an empty CP/M file system and mount it to the selected drive");

        Split split = window.splitRow().ratio(controller.isGeometryEditable() ? 0.4 : 0.47).grow();
        DriveTableModel model = new DriveTableModel(controller, this::setReadOnly);
        table = split.first().table(model).onEdit(model::edit)
                .wholeRows()
                .select(selectedDrive, 0)
                .grow();
        table.onSelect((row, column) -> selectDrive(row));
        table.onOpen((row, column) -> mount(row));

        Panel selected = split.second().column().gap(GROUP_GAP).grow();
        Panel details = selected.stack();
        for (int i = 0; i < controller.getDriveCount(); i++) {
            driveDetails.add(new DriveDetails(details.column(), controller, settings, i, this::refreshSelectedDrive));
        }
        cpmFiles = new CpmFilesSection(selected.column().grow(), dialogs, controller);
        activity = window.label(getActivity()).style(Style.MUTED);

        controller.setChangeListener(this::update);
    }

    public void show() {
        selectDrive(selectedDrive); // before the window computes its size
        window.show();
        update();
    }

    private void update() {
        if (window.isOpen()) {
            table.update();
            driveDetails.get(selectedDrive).updateTracks();
            activity.text(getActivity());
        }
    }

    private String getActivity() {
        return "Last operation: " + controller.getActivity();
    }

    private void selectDrive(int row) {
        if (row >= 0) {
            selectedDrive = row;
            unmount.enabled(controller.getImage(row).isPresent());
            for (int i = 0; i < driveDetails.size(); i++) {
                driveDetails.get(i).visible(i == row);
            }
            driveDetails.get(row).update();
            cpmFiles.show(row);
        }
    }

    private void refreshSelectedDrive() {
        selectDrive(selectedDrive);
    }

    private void mount(int row) {
        dialogs.openFile("Mount disk image to drive " + controller.getDriveName(row), getDirectory(row), IMAGE_TYPES)
                .ifPresent(image -> attach(row, image));
    }

    private void unmount() {
        int row = selectedDrive;
        if (run("Cannot unmount the image", () -> controller.detach(row))) {
            settings.saveImage(controller, row);
        }
        refreshSelectedDrive();
    }

    private void create(ImageAction action) {
        int row = selectedDrive;
        dialogs.saveFile("New disk image", getDirectory(row), IMAGE_TYPES).ifPresent(image -> {
            directory = image.toAbsolutePath().getParent();
            if (run("Cannot create " + image, () -> action.run(image))) {
                attach(row, image);
            }
        });
    }

    private void attach(int row, Path image) {
        directory = image.toAbsolutePath().getParent();
        boolean readOnly = Files.exists(image) && !Files.isWritable(image);
        if (run("Cannot mount " + image, () -> controller.attach(row, image, readOnly))) {
            settings.saveImage(controller, row);
        }
        refreshSelectedDrive();
    }

    private void setReadOnly(int row, boolean on) {
        controller.getImage(row).ifPresent(image -> {
            if (run("Cannot change write protection of " + image, () -> controller.attach(row, image, on))) {
                settings.saveReadOnly(controller, row);
            }
        });
        refreshSelectedDrive();
    }

    private Path getDirectory(int row) {
        return controller.getImage(row).map(Path::toAbsolutePath).map(Path::getParent).orElse(directory);
    }

    private boolean run(String errorMessage, Action action) {
        try {
            action.run();
            return true;
        } catch (IOException | IllegalArgumentException e) {
            dialogs.showError(errorMessage + ": " + ErrorText.of(e), TITLE);
            return false;
        }
    }

    private interface Action {
        void run() throws IOException;
    }

    private interface ImageAction {
        void run(Path image) throws IOException;
    }
}
