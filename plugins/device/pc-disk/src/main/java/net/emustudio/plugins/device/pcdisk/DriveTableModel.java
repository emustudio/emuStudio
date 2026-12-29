/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * One row per drive, with its image and write protection. The drive which works on a command is highlighted.
 */
final class DriveTableModel implements TableModel {
    static final int COLUMN_DRIVE = 0;
    static final int COLUMN_IMAGE = 1;
    static final int COLUMN_WRITE_PROTECT = 2;

    private static final String[] COLUMNS = {"Drive", "Image", "Write protect"};
    private static final int[] COLUMN_LENGTHS = {5, 0, 13};

    private final FixedDiskController controller;
    private final DiskDrive[] drives;
    private final BiConsumer<DiskDrive, Boolean> onProtect;

    /**
     * @param controller controller of the drives
     * @param drives     the drives
     * @param onProtect  changes write protection of a drive when the user wants it
     */
    DriveTableModel(FixedDiskController controller, DiskDrive[] drives, BiConsumer<DiskDrive, Boolean> onProtect) {
        this.controller = Objects.requireNonNull(controller);
        this.drives = Objects.requireNonNull(drives);
        this.onProtect = Objects.requireNonNull(onProtect);
    }

    @Override
    public int getRowCount() {
        return drives.length;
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
    public boolean isToggle(int column) {
        return column == COLUMN_WRITE_PROTECT;
    }

    @Override
    public String getText(int row, int column) {
        DiskDrive drive = drives[row];
        switch (column) {
            case COLUMN_DRIVE:
                return String.valueOf(row);
            case COLUMN_IMAGE:
                Path image = drive.mountedImage();
                return image == null ? "" : image.getFileName().toString();
            case COLUMN_WRITE_PROTECT:
                return String.valueOf(drive.isReadOnly());
            default:
                throw new IllegalArgumentException("No column " + column);
        }
    }

    @Override
    public String getTooltip(int row, int column) {
        switch (column) {
            case COLUMN_IMAGE:
                Path image = drives[row].mountedImage();
                return image == null ? "" : image.toString();
            case COLUMN_WRITE_PROTECT:
                return "The computer can read the disk, but every write fails";
            default:
                return "";
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        Set<Style> styles = EnumSet.noneOf(Style.class);
        if (controller.status().isBusy(row)) {
            styles.add(Style.HIGHLIGHT);
        }
        if (!drives[row].isMounted()) {
            styles.add(Style.MUTED);
        }
        return styles;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_WRITE_PROTECT;
    }

    @Override
    public void setText(int row, int column, String text) {
        if (column != COLUMN_WRITE_PROTECT) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        onProtect.accept(drives[row], Boolean.parseBoolean(text));
    }
}
