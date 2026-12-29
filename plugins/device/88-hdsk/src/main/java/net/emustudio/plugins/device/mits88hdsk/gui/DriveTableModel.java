/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88hdsk.DriveController;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * One row per disk, with its image and write protection. A drive of the MITS controller has two rows: a removable
 * cartridge and a fixed disk.
 */
final class DriveTableModel implements TableModel {
    private final DriveController controller;
    private final ProtectAction onProtect;
    private final List<Kind> columns;

    /**
     * @param controller controller with the drives
     * @param onProtect  changes write protection of a drive
     */
    DriveTableModel(DriveController controller, ProtectAction onProtect) {
        this.controller = Objects.requireNonNull(controller);
        this.onProtect = Objects.requireNonNull(onProtect);
        this.columns = controller.isGeometryEditable()
                ? List.of(Kind.DRIVE, Kind.IMAGE, Kind.WRITE_PROTECT) : List.of(Kind.values());
    }

    @Override
    public int getRowCount() {
        return controller.getDriveCount();
    }

    @Override
    public List<Column> getColumns() {
        return columns.stream().map(kind -> kind.column).collect(Collectors.toList());
    }

    @Override
    public Cell getCell(int row, int column) {
        Kind kind = columns.get(column);
        boolean mounted = controller.getImage(row).isPresent();
        Cell cell = Cell.of(getText(row, kind)).tooltip(getTooltip(row, kind));
        if (!mounted) {
            return cell.style(Style.MUTED);
        }
        return (kind == Kind.WRITE_PROTECT) ? cell.editable() : cell;
    }

    private String getText(int row, Kind kind) {
        switch (kind) {
            case DRIVE:
                if (columns.contains(Kind.DISK)) {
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

    private String getTooltip(int row, Kind kind) {
        switch (kind) {
            case IMAGE:
                return controller.getImage(row).map(String::valueOf).orElse("");
            case WRITE_PROTECT:
                return controller.getImage(row).isPresent()
                        ? "The image cannot be changed; the computer gets an error when it writes" : "Mount an image first";
            default:
                return "";
        }
    }

    /**
     * Changes the write protection.
     *
     * @throws IllegalArgumentException if it is another column
     */
    void edit(int row, int column, String text) {
        if (columns.get(column) != Kind.WRITE_PROTECT) {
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

    private enum Kind {
        DRIVE(Column.of("Drive").length(5)),
        DISK(Column.of("Disk").length(10)),
        IMAGE(Column.of("Image")),
        WRITE_PROTECT(Column.of("Write protect").length(13).toggle());

        private final Column column;

        Kind(Column column) {
            this.column = column;
        }
    }
}
