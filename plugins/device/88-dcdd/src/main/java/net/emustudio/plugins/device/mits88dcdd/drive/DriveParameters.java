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
package net.emustudio.plugins.device.mits88dcdd.drive;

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
