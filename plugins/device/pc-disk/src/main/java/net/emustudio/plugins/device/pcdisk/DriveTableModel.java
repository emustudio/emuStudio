/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * One row per drive, with its image and write protection. The drive which works on a command is highlighted.
 */
final class DriveTableModel implements TableModel {
    static final int COLUMN_DRIVE = 0;
    static final int COLUMN_IMAGE = 1;
    static final int COLUMN_WRITE_PROTECT = 2;

    private static final List<Column> COLUMNS = List.of(
            Column.of("Drive").length(5), Column.of("Image"), Column.of("Write protect").length(13).toggle()
    );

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
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        Cell cell = Cell.of(getText(row, column)).tooltip(getTooltip(row, column)).style(getStyle(row));
        return (column == COLUMN_WRITE_PROTECT) ? cell.editable() : cell;
    }

    /**
     * Changes the write protection.
     *
     * @throws IllegalArgumentException if it is another column
     */
    void edit(int row, int column, String text) {
        if (column != COLUMN_WRITE_PROTECT) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        onProtect.accept(drives[row], Boolean.parseBoolean(text));
    }

    private String getText(int row, int column) {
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

    private String getTooltip(int row, int column) {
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

    private Style[] getStyle(int row) {
        List<Style> styles = new ArrayList<>();
        if (controller.status().isBusy(row)) {
            styles.add(Style.HIGHLIGHT);
        }
        if (!drives[row].isMounted()) {
            styles.add(Style.MUTED);
        }
        return styles.toArray(new Style[0]);
    }
}
