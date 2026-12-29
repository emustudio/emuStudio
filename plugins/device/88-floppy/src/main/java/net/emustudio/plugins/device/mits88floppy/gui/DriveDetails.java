/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.util.List;
import java.util.Objects;

/**
 * Image, CP/M format and geometry of one drive. Each drive has its own fields: a number which the user is writing is
 * confirmed when the field loses the focus, and at that time another drive can be selected already.
 */
final class DriveDetails {
    private static final int LONGEST_PATH = 60;
    private static final String GEOMETRY_TOOLTIP = "A change moves the head to track 0 and deselects the drive";

    private final Panel panel;
    private final DiskController controller;
    private final Drive drive;
    private final DriveFormats formats;
    private final Runnable onEdit;
    private final Label image;
    private final Choice<String> format;

    /**
     * @param panel      empty panel for the fields
     * @param controller controller with the drive
     * @param drive      the drive
     * @param formats    CP/M formats of drives
     * @param onEdit     called after the user changed something; files on the image can be readable differently then
     */
    DriveDetails(Panel panel, DiskController controller, Drive drive, DriveFormats formats, Runnable onEdit) {
        this.panel = Objects.requireNonNull(panel);
        this.controller = Objects.requireNonNull(controller);
        this.drive = Objects.requireNonNull(drive);
        this.formats = Objects.requireNonNull(formats);
        this.onEdit = Objects.requireNonNull(onEdit);

        panel.label("Drive " + drive.getLetter()).style(Style.BOLD);
        image = panel.label("").style(Style.MUTED);
        format = panel.choice("CP/M format", List.of(DriveFormats.AUTOMATIC)).onChange(this::setFormat);
        if (controller.getType() == ControllerType.DCDD) {
            Panel sectorSize = panel.row("Sector size");
            geometryField(sectorSize, "", FloppySettings.MAX_SECTOR_SIZE, drive.getSectorSize())
                    .onChange(value -> setGeometry((int) value, drive.getSectorsPerTrack()));
            sectorSize.label("bytes").style(Style.MUTED);
            geometryField(panel, "Sectors per track", FloppySettings.MAX_SECTORS_PER_TRACK, drive.getSectorsPerTrack())
                    .onChange(value -> setGeometry(drive.getSectorSize(), (int) value));
        } else {
            panel.row("Sector size").label(drive.getSectorSize() + " bytes");
            panel.row("Sectors per track").label(String.valueOf(drive.getSectorsPerTrack()));
        }
        update();
    }

    void visible(boolean visible) {
        panel.visible(visible);
    }

    void update() {
        String path = drive.getImage().map(String::valueOf).orElse("");
        image.text(path.isEmpty() ? "No image" : shorten(path)).tooltip(path);
        format.format(choice -> formats.getText(drive, choice))
                .items(formats.getChoices(drive))
                .select(formats.getSelected(drive));
        if (formats.isUnknown(drive)) {
            format.style(Style.ERROR).tooltip("The format is not among the known CP/M formats");
        } else {
            format.style().tooltip("Format used for the files below and for new images");
        }
    }

    /**
     * Keeps the end of a path, because the window would be as wide as the longest one.
     */
    static String shorten(String path) {
        return (path.length() <= LONGEST_PATH) ? path : "…" + path.substring(path.length() - LONGEST_PATH + 1);
    }

    private static NumberField geometryField(Panel panel, String label, int max, int value) {
        return panel.numberField(label, 1, max).value(value).tooltip(GEOMETRY_TOOLTIP);
    }

    private void setFormat(String choice) {
        formats.select(drive, choice);
        edited();
    }

    private void setGeometry(int sectorSize, int sectorsPerTrack) {
        controller.setGeometry(drive.getIndex(), sectorSize, sectorsPerTrack);
        edited();
    }

    private void edited() {
        update();
        onEdit.run();
    }
}
