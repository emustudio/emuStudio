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
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.jcip.annotations.Immutable;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * CP/M disk formats which 88-DCDD knows. It needs them only to access files in the images, not for emulation.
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
