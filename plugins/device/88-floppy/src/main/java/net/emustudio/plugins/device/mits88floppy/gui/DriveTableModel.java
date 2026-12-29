/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * One row per drive, with its image and write protection.
 */
public class DriveTableModel implements TableModel {
    static final int COLUMN_DRIVE = 0;
    static final int COLUMN_IMAGE = 1;
    static final int COLUMN_WRITE_PROTECT = 2;

    private static final String[] COLUMNS = {"Drive", "Image", "Write protect"};
    private static final int[] COLUMN_LENGTHS = {5, 0, 13};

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

    @Override
    public String getTooltip(int row, int column) {
        switch (column) {
            case COLUMN_IMAGE:
                return getImageText(controller.getDrive(row), Function.identity());
            case COLUMN_WRITE_PROTECT:
                return "The image cannot be changed; data written by the computer are ignored";
            default:
                return "";
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        Drive drive = controller.getDrive(row);
        Set<Style> styles = EnumSet.noneOf(Style.class);
        if (controller.getCurrentDrive().filter(current -> current == drive).isPresent()) {
            styles.add(Style.HIGHLIGHT);
        }
        if (drive.isSelected()) {
            styles.add(Style.BOLD);
        }
        if (!drive.isMounted()) {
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
        controller.setWriteProtected(row, Boolean.parseBoolean(text));
        onEdit.run();
    }

    private static String getImageText(Drive drive, Function<Path, Path> shownPath) {
        boolean readOnlyFile = drive.isReadOnly() && !drive.isWriteProtected(); // the check box shows the protection
        return drive.getImage().map(shownPath).map(path -> path + (readOnlyFile ? " (read-only)" : "")).orElse("");
    }
}
