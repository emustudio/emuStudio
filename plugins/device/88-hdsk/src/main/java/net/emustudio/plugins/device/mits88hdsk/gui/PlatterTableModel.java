/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88hdsk.DriveController;

import java.util.Objects;
import java.util.Set;

/**
 * Disks of the MITS controller. Each drive has two rows: a removable cartridge and a fixed disk.
 */
final class PlatterTableModel implements TableModel {
    private static final int COLUMN_DRIVE = 0;
    private static final int COLUMN_DISK = 1;
    private static final int COLUMN_HEADS = 2;
    private static final int COLUMN_IMAGE = 3;
    private static final int COLUMN_ACCESS = 4;

    private static final String[] COLUMNS = {"Drive", "Disk", "Heads", "Image", "Access"};
    private static final int[] COLUMN_LENGTHS = {6, 19, 6, 28, 0};

    private final DriveController controller;

    PlatterTableModel(DriveController controller) {
        this.controller = Objects.requireNonNull(controller);
    }

    @Override
    public int getRowCount() {
        return controller.getDriveCount();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public int getColumnLength(int column) {
        return COLUMN_LENGTHS[column];
    }

    @Override
    public String getText(int row, int column) {
        boolean removable = row % 2 == 0;
        switch (column) {
            case COLUMN_DRIVE:
                return removable ? String.valueOf(row / 2) : "";
            case COLUMN_DISK:
                return removable ? "Removable cartridge" : "Fixed disk";
            case COLUMN_HEADS:
                return removable ? "0-1" : "2-3";
            case COLUMN_IMAGE:
                return controller.getImage(row).map(image -> image.getFileName().toString()).orElse("no image");
            case COLUMN_ACCESS:
                return controller.getImage(row).isPresent() && controller.isReadOnly(row) ? "read-only" : "";
            default:
                throw new IllegalArgumentException("No column " + column);
        }
    }

    @Override
    public String getTooltip(int row, int column) {
        return column == COLUMN_IMAGE ? controller.getImage(row).map(String::valueOf).orElse("") : "";
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        if (column == COLUMN_DRIVE) {
            return Set.of(Style.BOLD);
        }
        return controller.getImage(row).isEmpty() ? Set.of(Style.MUTED) : Set.of();
    }
}
