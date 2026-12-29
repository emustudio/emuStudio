/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88hdsk.DriveController;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One row per disk, with its image and write protection. A drive of the MITS controller has two rows: a removable
 * cartridge and a fixed disk.
 */
final class DriveTableModel implements TableModel {
    private final DriveController controller;
    private final ProtectAction onProtect;
    private final List<Column> columns;

    /**
     * @param controller controller with the drives
     * @param onProtect  changes write protection of a drive
     */
    DriveTableModel(DriveController controller, ProtectAction onProtect) {
        this.controller = Objects.requireNonNull(controller);
        this.onProtect = Objects.requireNonNull(onProtect);
        this.columns = controller.isGeometryEditable()
                ? List.of(Column.DRIVE, Column.IMAGE, Column.WRITE_PROTECT) : List.of(Column.values());
    }

    @Override
    public int getRowCount() {
        return controller.getDriveCount();
    }

    @Override
    public int getColumnCount() {
        return columns.size();
    }

    @Override
    public String getColumnName(int column) {
        return columns.get(column).name;
    }

    @Override
    public int getColumnLength(int column) {
        return columns.get(column).length;
    }

    @Override
    public boolean isToggle(int column) {
        return columns.get(column) == Column.WRITE_PROTECT;
    }

    @Override
    public String getText(int row, int column) {
        switch (columns.get(column)) {
            case DRIVE:
                if (columns.contains(Column.DISK)) {
                    return isRemovable(row) ? String.valueOf(row / 2) : "";
                }
                return controller.getDriveName(row);
            case DISK:
                return isRemovable(row) ? "Removable" : "Fixed";
            case IMAGE:
                return controller.getImage(row).map(image -> String.valueOf(image.getFileName())).orElse("");
            default:
                return String.valueOf(controller.isReadOnly(row));
        }
    }

    @Override
    public String getTooltip(int row, int column) {
        switch (columns.get(column)) {
            case IMAGE:
                return controller.getImage(row).map(String::valueOf).orElse("");
            case WRITE_PROTECT:
                return controller.getImage(row).isPresent()
                        ? "The image cannot be changed; the computer gets an error when it writes" : "Mount an image first";
            default:
                return "";
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        Set<Style> styles = EnumSet.noneOf(Style.class);
        if (controller.getImage(row).isEmpty()) {
            styles.add(Style.MUTED);
        }
        return styles;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return isToggle(column) && controller.getImage(row).isPresent();
    }

    @Override
    public void setText(int row, int column, String text) {
        if (!isToggle(column)) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        onProtect.protect(row, Boolean.parseBoolean(text));
    }

    /**
     * @param row disk of the MITS controller
     * @return true if it is a removable cartridge, false if it is a fixed disk
     */
    static boolean isRemovable(int row) {
        return row % 2 == 0;
    }

    interface ProtectAction {
        void protect(int drive, boolean on);
    }

    private enum Column {
        DRIVE("Drive", 5),
        DISK("Disk", 10),
        IMAGE("Image", 0),
        WRITE_PROTECT("Write protect", 13);

        private final String name;
        private final int length;

        Column(String name, int length) {
            this.name = name;
            this.length = length;
        }
    }
}
