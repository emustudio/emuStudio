/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88mds.MdsController;
import net.emustudio.plugins.device.mits88mds.MdsSettings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Window with minidisk drives. The user mounts and unmounts images here.
 */
public final class MdsWindow {
    private static final String TITLE = "Minidisk drives";
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk"));

    private final MdsController controller;
    private final MdsSettings settings;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;

    public MdsWindow(GUI gui, Dialogs dialogs, String title, MdsController controller, MdsSettings settings) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", () -> mount(getSelectedDrive()))
                .icon(MdsWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a minidisk image to the selected drive (or double-click the drive)");
        toolbar.button("Unmount", this::unmount)
                .icon(MdsWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the image from the selected drive");
        table = window.table(new Drives()).wholeRows().grow();
        table.onOpen((row, column) -> mount(row));

        controller.setChangeListener(this::update);
    }

    public void show() {
        window.show();
        update();
    }

    private void update() {
        if (window.isOpen()) {
            table.update();
        }
    }

    private int getSelectedDrive() {
        return Math.max(0, table.getSelectedRow());
    }

    private void mount(int drive) {
        Path directory = controller.getImage(drive).map(Path::toAbsolutePath).map(Path::getParent).orElse(null);
        dialogs.openFile("Mount minidisk image to drive " + drive, directory, IMAGE_TYPES).ifPresent(image -> {
            try {
                controller.attach(drive, image);
                settings.setImage(drive, image);
            } catch (IOException e) {
                dialogs.showError("Cannot mount " + image + ": " + e.getMessage(), TITLE);
            }
        });
    }

    private void unmount() {
        int drive = getSelectedDrive();
        try {
            controller.detach(drive);
            settings.setImage(drive, null);
        } catch (IOException e) {
            dialogs.showError("Cannot unmount the image: " + e.getMessage(), TITLE);
        }
    }

    private final class Drives implements TableModel {
        private static final int COLUMN_DRIVE = 0;
        private static final int COLUMN_IMAGE = 1;
        private static final int COLUMN_TRACK = 2;
        private static final int COLUMN_SECTOR = 3;

        private final String[] columns = {"Drive", "Image", "Track", "Sector"};
        private final int[] lengths = {5, 0, 5, 6};

        @Override
        public int getRowCount() {
            return MdsController.DRIVE_COUNT;
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public int getColumnLength(int column) {
            return lengths[column];
        }

        @Override
        public boolean isNumeric(int column) {
            return column != COLUMN_IMAGE;
        }

        @Override
        public String getText(int row, int column) {
            switch (column) {
                case COLUMN_DRIVE:
                    return String.valueOf(row);
                case COLUMN_IMAGE:
                    return controller.getImage(row).map(Path::toString).orElse("");
                case COLUMN_TRACK:
                    return String.valueOf(controller.getTrack(row));
                case COLUMN_SECTOR:
                    return String.valueOf(controller.getSector(row));
                default:
                    throw new IllegalArgumentException("No column " + column);
            }
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            if (controller.isSelected(row)) {
                return Set.of(Style.BOLD);
            }
            return controller.getImage(row).isEmpty() ? Set.of(Style.MUTED) : Set.of();
        }
    }
}
