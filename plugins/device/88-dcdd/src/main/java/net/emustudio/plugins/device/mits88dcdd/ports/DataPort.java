/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.ports;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;

import java.util.Objects;

import static net.emustudio.plugins.device.mits88dcdd.gui.Constants.DIALOG_TITLE;

/**
 * Port 3, Data port.
 * <p>
 * IN: read data
 * OUT: write data
 */
public class DataPort implements DeviceContext<Integer, Integer> {
    private final DriveCollection disk;

    public DataPort(DriveCollection disk) {
        this.disk = Objects.requireNonNull(disk);
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    @Override
    public Integer readData(int portAddress) {
        return disk.getCurrentDrive().map(Drive::readData).orElse((byte) 0) & 0xFF;
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        disk.getCurrentDrive().ifPresent(drive -> drive.writeData(data.byteValue()));
    }

    @Override
    public String getName() {
        return DIALOG_TITLE + " Data Port";
    }
}
