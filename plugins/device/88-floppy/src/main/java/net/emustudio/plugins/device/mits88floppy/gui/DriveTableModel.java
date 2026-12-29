/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * One row per drive, with its image and write protection.
 */
public class DriveTableModel implements TableModel {
    static final int COLUMN_DRIVE = 0;
    static final int COLUMN_IMAGE = 1;
    static final int COLUMN_WRITE_PROTECT = 2;

    private static final List<Column> COLUMNS = List.of(
            Column.of("Drive").length(5), Column.of("Image"), Column.of("Write protect").length(13).toggle()
    );

    private final DiskController controller;
    private final Runnable onEdit;

    /**
     * @param controller controller with the drives
     * @param onEdit     called after the user changed the write protection of a drive
     */
    public DriveTableModel(DiskController controller, Runnable onEdit) {
        this.controller = Objects.requireNonNull(controller);
        this.onEdit = Objects.requireNonNull(onEdit);
    }

    @Override
    public int getRowCount() {
        return controller.getDrives().size();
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
    public void edit(int row, int column, String text) {
        if (column != COLUMN_WRITE_PROTECT) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        controller.setWriteProtected(row, Boolean.parseBoolean(text));
        onEdit.run();
    }

    private String getText(int row, int column) {
        Drive drive = controller.getDrive(row);
        switch (column) {
            case COLUMN_DRIVE:
                return String.valueOf(drive.getLetter());
            case COLUMN_IMAGE:
                return getImageText(drive, Path::getFileName);
            case COLUMN_WRITE_PROTECT:
                return String.valueOf(drive.isWriteProtected());
            default:
                throw new IllegalArgumentException("No column " + column);
        }
    }

    private String getTooltip(int row, int column) {
        switch (column) {
            case COLUMN_IMAGE:
                return getImageText(controller.getDrive(row), Function.identity());
            case COLUMN_WRITE_PROTECT:
                return "The image cannot be changed; data written by the computer are ignored";
            default:
                return "";
        }
    }

    private Style[] getStyle(int row) {
        Drive drive = controller.getDrive(row);
        List<Style> styles = new ArrayList<>();
        if (controller.getCurrentDrive().filter(current -> current == drive).isPresent()) {
            styles.add(Style.HIGHLIGHT);
        }
        if (drive.isSelected()) {
            styles.add(Style.BOLD);
        }
        if (!drive.isMounted()) {
            styles.add(Style.MUTED);
        }
        return styles.toArray(new Style[0]);
    }

    private static String getImageText(Drive drive, Function<Path, Path> shownPath) {
        boolean readOnlyFile = drive.isReadOnly() && !drive.isWriteProtected(); // the check box shows the protection
        return drive.getImage().map(shownPath).map(path -> path + (readOnlyFile ? " (read-only)" : "")).orElse("");
    }
}
