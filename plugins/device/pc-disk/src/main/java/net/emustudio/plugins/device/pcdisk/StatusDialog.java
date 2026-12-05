/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcdisk.gui.DiskStatusDialog;

import javax.swing.*;

final class StatusDialog extends DiskStatusDialog {
    private final FixedDiskController controller;
    private JLabel irq;
    private JLabel dmaChannel;
    private JLabel selectedDrive;
    private JLabel status;
    private JLabel mask;
    private JLabel sense;
    private JLabel dma;
    private JLabel resultBytes;

    StatusDialog(JFrame parent, String title, GUI gui, FixedDiskController controller, DiskDrive[] drives) {
        super(parent, title, gui, DeviceImpl::driveName, drives);
        this.controller = controller;
        buildContent();
    }

    @Override protected void addFlags(JPanel flags) {
        irq = addValue(flags, "IRQ");
        dmaChannel = addValue(flags, "DMA channel");
        selectedDrive = addValue(flags, "Drive select");
        status = addValue(flags, "Status");
        mask = addValue(flags, "Mask");
        sense = addValue(flags, "Sense");
        dma = addValue(flags, "DMA");
        resultBytes = addValue(flags, "Result bytes");
    }

    @Override protected void updateControllerStatus(int viewedDrive) {
        FixedDiskController.Status current = controller.snapshot(viewedDrive);
        for (int i = 0; i < FixedDiskController.DRIVE_COUNT; i++) {
            setDriveActive(i, current.busy && current.selectedDrive == i);
        }
        boolean active = current.busy && current.selectedDrive == viewedDrive;
        setDriveStatus(DeviceImpl.driveName(viewedDrive) + (active ? " active" : " idle"));
        irq.setText(Integer.toString(current.irq));
        dmaChannel.setText(Integer.toString(current.dmaChannel));
        selectedDrive.setText(Integer.toString(current.selectedDrive));
        status.setText(hex(current.status));
        mask.setText(hex(current.mask));
        sense.setText(hex(current.sense));
        dma.setText(current.pendingDma ? "Pending" : "Idle");
        resultBytes.setText(Integer.toString(current.resultBytes));
        setPosition(current.cylinder, current.head, current.sector);
    }
}
