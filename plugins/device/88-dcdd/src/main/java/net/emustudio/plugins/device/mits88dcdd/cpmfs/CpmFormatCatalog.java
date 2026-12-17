/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.emulib.io.cpmfs.CpmFormat;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/**
 * CP/M disk formats installed with 88-DCDD.
 */
public final class CpmFormatCatalog {

    private CpmFormatCatalog() {
    }

    public static Path defaultPath() {
        return Path.of(System.getProperty("emustudio.home", System.getProperty("user.dir")),
                "config", "88-dcdd", "cpm-formats.toml");
    }

    public static List<CpmFormat> loadForDrive(int sectorSize, int sectorsPerTrack) {
        return CpmFormat.load(defaultPath()).stream()
                .filter(format -> format.sectorSize == sectorSize && format.dpb.driveSpt == sectorsPerTrack)
                .collect(Collectors.toList());
    }
}
