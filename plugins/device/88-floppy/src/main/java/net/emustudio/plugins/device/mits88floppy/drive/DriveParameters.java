/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.Immutable;

/**
 * Snapshot of the head position and status registers of a drive.
 */
@Immutable
public final class DriveParameters {
    public final int port1status;
    public final int port2status;
    public final int track;
    public final int sector;
    public final int sectorOffset;

    public DriveParameters(byte port1status, byte port2status, int track, int sector, int sectorOffset) {
        this.port1status = port1status & 0xFF;
        this.port2status = port2status & 0xFF;
        this.track = track;
        this.sector = sector;
        this.sectorOffset = sectorOffset;
    }

    @Override
    public String toString() {
        return "T=" + track + "; S=" + sector + "; O=" + sectorOffset
                + "; port1=" + Numbers.formatBinary(port1status, 8, 4) + "; port2=" + Numbers.formatBinary(port2status, 8, 4);
    }
}
