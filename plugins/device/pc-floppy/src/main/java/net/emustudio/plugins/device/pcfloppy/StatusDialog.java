/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcfloppy.gui.DiskStatusDialog;

import javax.swing.*;

final class StatusDialog extends DiskStatusDialog {
    private final FloppyController controller;
    private final int driveCount;
    private JLabel selectedDrive;
    private JLabel irq;
    private JLabel dmaChannel;
    private JLabel mainStatus;
    private JLabel outputRegister;
    private JLabel command;
    private JLabel resultBytes;

    StatusDialog(JFrame parent, String title, GUI gui, FloppyController controller, DiskDrive[] drives) {
        super(parent, title, gui, DeviceImpl::driveName, drives);
        this.controller = controller;
        driveCount = drives.length;
        buildContent();
    }

    @Override
    protected void addFlags(JPanel flags) {
        irq = addValue(flags, "IRQ");
        dmaChannel = addValue(flags, "DMA channel");
        selectedDrive = addValue(flags, "Drive select");
        mainStatus = addValue(flags, "Main status");
        outputRegister = addValue(flags, "Output register");
        command = addValue(flags, "Command");
        resultBytes = addValue(flags, "Result bytes");
    }

    @Override
    protected void updateControllerStatus(int viewedDrive) {
        FloppyController.Status current = controller.snapshot(viewedDrive);
        for (int i = 0; i < driveCount; i++) {
            setDriveActive(i, current.driveSelect() == i && current.motorOn(i));
        }
        setDriveStatus(DeviceImpl.driveName(viewedDrive) + " motor " + (current.motorOn(viewedDrive) ? "on" : "off"));
        irq.setText(Integer.toString(current.irq));
        dmaChannel.setText(Integer.toString(current.dmaChannel));
        selectedDrive.setText(DeviceImpl.driveName(current.driveSelect()));
        mainStatus.setText(hex(current.mainStatus));
        outputRegister.setText(hex(current.outputRegister));
        command.setText(hex(current.command));
        resultBytes.setText(Integer.toString(current.resultBytes));
        setPosition(current.cylinder, current.head, current.sector);
    }
}
