/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88dcdd.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88dcdd.DcddSettings;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One row per drive. The geometry and the CP/M format can be edited.
 */
public class DriveTableModel implements TableModel {
    static final int COLUMN_DRIVE = 0;
    static final int COLUMN_IMAGE = 1;
    static final int COLUMN_SECTOR_SIZE = 2;
    static final int COLUMN_SECTORS_PER_TRACK = 3;
    static final int COLUMN_CPM_FORMAT = 4;
    static final int COLUMN_TRACK = 5;
    static final int COLUMN_SECTOR = 6;
    static final int COLUMN_OFFSET = 7;

    private static final String[] COLUMNS = {
            "Drive", "Image", "Sector size", "Sectors/track", "CP/M format", "Track", "Sector", "Offset"
    };
    private static final int[] COLUMN_LENGTHS = {5, 0, 11, 13, 22, 5, 6, 6};
    private static final String AUTO = " (auto)";

    private final DiskController controller;
    private final DcddSettings settings;
    private final CpmFormatCatalog catalog;

    public DriveTableModel(DiskController controller, DcddSettings settings, CpmFormatCatalog catalog) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.catalog = Objects.requireNonNull(catalog);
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
    public String getText(int row, int column) {
        Drive drive = controller.getDrive(row);
        switch (column) {
            case COLUMN_DRIVE:
                return String.valueOf(drive.getLetter());
            case COLUMN_IMAGE:
                return drive.getImage().map(image -> image + (drive.isReadOnly() ? " (read-only)" : "")).orElse("");
            case COLUMN_SECTOR_SIZE:
                return String.valueOf(drive.getSectorSize());
            case COLUMN_SECTORS_PER_TRACK:
                return String.valueOf(drive.getSectorsPerTrack());
            case COLUMN_CPM_FORMAT:
                return getFormatText(drive);
            case COLUMN_TRACK:
                return String.valueOf(drive.getTrack());
            case COLUMN_SECTOR:
                return String.valueOf(drive.getSector());
            case COLUMN_OFFSET:
                return String.valueOf(drive.getOffset());
            default:
                throw new IllegalArgumentException("No column " + column);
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
        if (column == COLUMN_CPM_FORMAT && isFormatUnknown(drive)) {
            styles.add(Style.ERROR);
        }
        if (column >= COLUMN_SECTOR_SIZE && column != COLUMN_CPM_FORMAT) {
            styles.add(Style.MONOSPACE);
        }
        return styles;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_SECTOR_SIZE || column == COLUMN_SECTORS_PER_TRACK || column == COLUMN_CPM_FORMAT;
    }

    @Override
    public void setText(int row, int column, String text) {
        Drive drive = controller.getDrive(row);
        switch (column) {
            case COLUMN_SECTOR_SIZE:
                controller.setGeometry(row, Numbers.parseInt(text.trim()), drive.getSectorsPerTrack());
                break;
            case COLUMN_SECTORS_PER_TRACK:
                controller.setGeometry(row, drive.getSectorSize(), Numbers.parseInt(text.trim()));
                break;
            case COLUMN_CPM_FORMAT:
                setFormat(drive, text.trim());
                break;
            default:
                throw new IllegalArgumentException("The cell cannot be edited");
        }
    }

    private void setFormat(Drive drive, String text) {
        if (text.equals(getFormatText(drive).trim())) {
            return;
        }
        if (!text.isEmpty() && catalog.find(text).isEmpty()) {
            throw new IllegalArgumentException("Unknown CP/M format; use one of " + String.join(", ", catalog.getIds())
                    + ", or leave it empty to use the first format with the geometry of the drive");
        }
        settings.setCpmFormat(drive.getIndex(), text);
    }

    private String getFormatText(Drive drive) {
        Optional<String> selected = settings.getCpmFormat(drive.getIndex());
        if (selected.isPresent()) {
            return selected.get();
        }
        return catalog.find(Optional.empty(), drive.getSectorSize(), drive.getSectorsPerTrack())
                .map(format -> format.id + AUTO)
                .orElse("");
    }

    private boolean isFormatUnknown(Drive drive) {
        return settings.getCpmFormat(drive.getIndex()).filter(id -> catalog.find(id).isEmpty()).isPresent();
    }
}
