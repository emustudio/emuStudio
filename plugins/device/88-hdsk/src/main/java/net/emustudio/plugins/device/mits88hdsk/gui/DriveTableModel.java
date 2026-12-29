/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88hdsk.DriveController;
import net.emustudio.plugins.device.mits88hdsk.HdskSettings;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * One row per drive. The geometry can be edited if the controller supports it.
 */
final class DriveTableModel implements TableModel {
    private static final int COLUMN_DRIVE = 0;
    private static final int COLUMN_IMAGE = 1;
    private static final int COLUMN_SECTOR_SIZE = 2;
    private static final int COLUMN_SECTORS_PER_TRACK = 3;
    private static final int COLUMN_TRACKS = 4;

    private static final String[] COLUMNS = {"Drive", "Image", "Sector size", "Sectors/track", "Tracks"};
    private static final int[] COLUMN_LENGTHS = {11, 0, 11, 13, 6};

    private final DriveController controller;
    private final HdskSettings settings;

    DriveTableModel(DriveController controller, HdskSettings settings) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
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
    public boolean isNumeric(int column) {
        return column >= COLUMN_SECTOR_SIZE;
    }

    @Override
    public String getText(int row, int column) {
        switch (column) {
            case COLUMN_DRIVE:
                return controller.getDriveName(row);
            case COLUMN_IMAGE:
                return controller.getImage(row).map(image -> image + (controller.isReadOnly(row) ? " (read-only)" : "")).orElse("");
            case COLUMN_SECTOR_SIZE:
                return String.valueOf(controller.getSectorSize(row));
            case COLUMN_SECTORS_PER_TRACK:
                return String.valueOf(controller.getSectorsPerTrack(row));
            case COLUMN_TRACKS:
                return String.valueOf(controller.getTracks(row));
            default:
                throw new IllegalArgumentException("No column " + column);
        }
    }

    @Override
    public String getTooltip(int row, int column) {
        return column == COLUMN_IMAGE ? getText(row, column) : "";
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        Set<Style> styles = EnumSet.noneOf(Style.class);
        if (controller.getImage(row).isEmpty()) {
            styles.add(Style.MUTED);
        }
        if (isNumeric(column)) {
            styles.add(Style.MONOSPACE);
        }
        return styles;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return controller.isGeometryEditable() && (column == COLUMN_SECTOR_SIZE || column == COLUMN_SECTORS_PER_TRACK);
    }

    @Override
    public void setText(int row, int column, String text) {
        int value = Numbers.parseInt(text.trim());
        if (column == COLUMN_SECTOR_SIZE) {
            controller.setGeometry(row, value, controller.getSectorsPerTrack(row));
        } else {
            controller.setGeometry(row, controller.getSectorSize(row), value);
        }
        settings.saveGeometry(controller, row);
    }
}
