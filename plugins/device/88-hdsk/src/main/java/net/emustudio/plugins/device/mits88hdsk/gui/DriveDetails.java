/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.device.mits88hdsk.DriveController;
import net.emustudio.plugins.device.mits88hdsk.HardDisk;
import net.emustudio.plugins.device.mits88hdsk.HdskSettings;

import java.util.Objects;

/**
 * Image and geometry of one drive. Each drive has its own fields: a number which the user is writing is confirmed when
 * the field loses the focus, and at that time another drive can be selected already.
 */
final class DriveDetails {
    private static final int LONGEST_PATH = 60;
    private static final String GEOMETRY_TOOLTIP = "The number of tracks follows from the size of the image";

    private final Panel panel;
    private final DriveController controller;
    private final HdskSettings settings;
    private final int drive;
    private final Runnable onEdit;
    private final Label image;
    private final Label tracks;

    /**
     * @param panel      empty panel for the fields
     * @param controller controller with the drive
     * @param settings   settings where the geometry is saved
     * @param drive      drive index
     * @param onEdit     called after the user changed the geometry; files on the image can be readable differently then
     */
    DriveDetails(Panel panel, DriveController controller, HdskSettings settings, int drive, Runnable onEdit) {
        this.panel = Objects.requireNonNull(panel);
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.drive = drive;
        this.onEdit = Objects.requireNonNull(onEdit);

        panel.label("Drive " + controller.getDriveName(drive)).style(Style.BOLD);
        image = panel.label("").style(Style.MUTED);
        if (controller.isGeometryEditable()) {
            Panel sectorSize = panel.row("Sector size");
            Choice<Integer> size = sectorSize.choice("", HardDisk.SECTOR_SIZES)
                    .select(controller.getSectorSize(drive))
                    .tooltip(GEOMETRY_TOOLTIP);
            size.onChange(value -> setGeometry(value, controller.getSectorsPerTrack(drive)));
            sectorSize.label("bytes").style(Style.MUTED);
            NumberField sectors = panel.numberField("Sectors per track", HardDisk.MIN_SECTORS_PER_TRACK,
                    HardDisk.MAX_SECTORS_PER_TRACK);
            sectors.value(controller.getSectorsPerTrack(drive))
                    .tooltip(GEOMETRY_TOOLTIP)
                    .onChange(value -> setGeometry(controller.getSectorSize(drive), (int) value));
        } else {
            panel.row("Heads").label(DriveTableModel.isRemovable(drive) ? "0-1" : "2-3");
            panel.row("Sector size").label(controller.getSectorSize(drive) + " bytes");
            panel.row("Sectors per track").label(String.valueOf(controller.getSectorsPerTrack(drive)));
        }
        tracks = panel.row("Tracks").label("");
        update();
    }

    void visible(boolean visible) {
        panel.visible(visible);
    }

    void update() {
        String path = controller.getImage(drive).map(String::valueOf).orElse("");
        image.text(path.isEmpty() ? "No image" : shorten(path)).tooltip(path);
        updateTracks();
    }

    /**
     * Shows the number of tracks, which grows when the computer writes behind the end of the image. It can be called
     * from any thread.
     */
    void updateTracks() {
        tracks.text(String.valueOf(controller.getTracks(drive)));
    }

    /**
     * Keeps the end of a path, because the window would be as wide as the longest one.
     */
    static String shorten(String path) {
        return (path.length() <= LONGEST_PATH) ? path : "…" + path.substring(path.length() - LONGEST_PATH + 1);
    }

    private void setGeometry(int sectorSize, int sectorsPerTrack) {
        controller.setGeometry(drive, sectorSize, sectorsPerTrack);
        settings.saveGeometry(controller, drive);
        update();
        onEdit.run();
    }
}
