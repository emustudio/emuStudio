/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * CP/M formats of drives. The format is either selected by the user, or the first one with the geometry of the drive.
 */
final class DriveFormats {
    static final String AUTOMATIC = "";

    private final FloppySettings settings;
    private final CpmFormatCatalog catalog;

    DriveFormats(FloppySettings settings, CpmFormatCatalog catalog) {
        this.settings = Objects.requireNonNull(settings);
        this.catalog = Objects.requireNonNull(catalog);
    }

    /**
     * @return format of the drive; empty if it is not known
     */
    Optional<CpmFormat> find(Drive drive) {
        return catalog.find(settings.getCpmFormat(drive.getIndex()), drive.getSectorSize(), drive.getSectorsPerTrack());
    }

    /**
     * @return {@link #AUTOMATIC} and IDs of known formats; also the selected one if it is not known
     */
    List<String> getChoices(Drive drive) {
        List<String> choices = new ArrayList<>();
        choices.add(AUTOMATIC);
        choices.addAll(catalog.getIds());
        if (isUnknown(drive)) {
            choices.add(getSelected(drive));
        }
        return choices;
    }

    /**
     * @return ID of the format selected for the drive, or {@link #AUTOMATIC}
     */
    String getSelected(Drive drive) {
        return settings.getCpmFormat(drive.getIndex()).orElse(AUTOMATIC);
    }

    void select(Drive drive, String choice) {
        settings.setCpmFormat(drive.getIndex(), choice);
    }

    String getText(Drive drive, String choice) {
        if (!choice.equals(AUTOMATIC)) {
            return choice;
        }
        return catalog.find(Optional.empty(), drive.getSectorSize(), drive.getSectorsPerTrack())
                .map(format -> format.id)
                .orElse("none") + " (auto)";
    }

    /**
     * @return true if the selected format is not in the catalog
     */
    boolean isUnknown(Drive drive) {
        return settings.getCpmFormat(drive.getIndex()).filter(id -> catalog.find(id).isEmpty()).isPresent();
    }
}
