/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * One row per drive. The CP/M format can be edited, and also the geometry if the controller is 88-DCDD.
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
    private final FloppySettings settings;
    private final CpmFormatCatalog catalog;
    private final Runnable onEdit;

    /**
     * @param controller controller with the drives
     * @param settings   settings with CP/M formats of the drives
     * @param catalog    known CP/M formats
     * @param onEdit     called after the user changed a cell; files on the image can be readable differently then
     */
    public DriveTableModel(DiskController controller, FloppySettings settings, CpmFormatCatalog catalog, Runnable onEdit) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.catalog = Objects.requireNonNull(catalog);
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
    public boolean isNumeric(int column) {
        return column >= COLUMN_SECTOR_SIZE && column != COLUMN_CPM_FORMAT;
    }

    @Override
    public String getText(int row, int column) {
        Drive drive = controller.getDrive(row);
        switch (column) {
            case COLUMN_DRIVE:
                return String.valueOf(drive.getLetter());
            case COLUMN_IMAGE:
                return getImageText(drive, Path::getFileName);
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
    public String getTooltip(int row, int column) {
        Drive drive = controller.getDrive(row);
        if (column == COLUMN_IMAGE) {
            return getImageText(drive, Function.identity());
        }
        if (column == COLUMN_CPM_FORMAT) {
            List<String> ids = catalog.getIds();
            String known = ids.isEmpty() ? "" : "Known CP/M formats: " + String.join(", ", ids)
                    + ". Leave it empty to use the first format with the geometry of the drive.";
            return isFormatUnknown(drive)
                    ? ("This CP/M format is not known; its files cannot be accessed. " + known).trim()
                    : known;
        }
        return "";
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
        if (isNumeric(column)) {
            styles.add(Style.MONOSPACE);
        }
        return styles;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_CPM_FORMAT || (controller.getType() == ControllerType.DCDD
                && (column == COLUMN_SECTOR_SIZE || column == COLUMN_SECTORS_PER_TRACK));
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
        onEdit.run();
    }

    private static String getImageText(Drive drive, Function<Path, Path> shownPath) {
        return drive.getImage().map(shownPath).map(path -> path + (drive.isReadOnly() ? " (read-only)" : "")).orElse("");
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
