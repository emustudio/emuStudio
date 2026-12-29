/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.jcip.annotations.Immutable;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * CP/M disk formats which 88-floppy knows. It needs them only to access files in the images, not for emulation.
 */
@Immutable
public class CpmFormatCatalog {
    private final List<CpmFormat> formats;

    public CpmFormatCatalog(List<CpmFormat> formats) {
        this.formats = List.copyOf(formats);
    }

    /**
     * Loads formats from a YAML file.
     *
     * @param file catalog file
     * @return the catalog
     * @throws IllegalArgumentException if the file cannot be read or is not valid
     */
    public static CpmFormatCatalog load(Path file) {
        return new CpmFormatCatalog(CpmFormat.load(file));
    }

    public List<CpmFormat> getFormats() {
        return formats;
    }

    public List<String> getIds() {
        return formats.stream().map(format -> format.id).collect(Collectors.toList());
    }

    public Optional<CpmFormat> find(String id) {
        return formats.stream().filter(format -> format.id.equals(id)).findFirst();
    }

    /**
     * Finds the format of a drive.
     *
     * @param selectedId      ID of the format selected for the drive; if empty, the first format with the geometry
     *                        is used
     * @param sectorSize      sector size of the drive
     * @param sectorsPerTrack sectors per track of the drive
     * @return the format; empty if no format matches
     */
    public Optional<CpmFormat> find(Optional<String> selectedId, int sectorSize, int sectorsPerTrack) {
        if (selectedId.isPresent()) {
            return find(selectedId.get());
        }
        return formats.stream()
                .filter(format -> format.sectorSize == sectorSize && format.dpb.driveSpt == sectorsPerTrack)
                .findFirst();
    }
}
