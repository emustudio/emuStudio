/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

/**
 * Live state of the Xebec adapter and the selected drive.
 */
final class StatusDialog extends DialogBase {
    private static final Icon DRIVE_ACTIVE = GUI.loadIcon("icons/green-indicator.png", StatusDialog.class);
    private static final Icon DRIVE_IDLE = GUI.loadIcon("icons/red-indicator.png", StatusDialog.class);

    private final GUI gui;
    private final FixedDiskController controller;
    private final DiskDrive[] drives;
    private final JToggleButton[] driveButtons;
    private final Timer refresh = new Timer(150, event -> updateStatus());
    private JLabel driveStatus, irq, dmaChannel, selectedDrive, status, mask, sense, dma, resultBytes;
    private JLabel cylinder, head, sector, nextImageSector, geometry, access;
    private JTextArea imagePath;
    private int viewedDrive;

    StatusDialog(JFrame parent, String title, GUI gui, FixedDiskController controller, DiskDrive[] drives) {
        super(parent, title, false);
        this.gui = gui;
        this.controller = controller;
        this.drives = drives;
        driveButtons = new JToggleButton[drives.length];
        buildContent();
    }

    private static String hex(int value) {
        return String.format("%02Xh", value);
    }

    @Override
    protected JComponent initializeComponents() {
        String columns = "[sg drives,grow]".repeat(drives.length);
        JPanel drivePanel = gui.section("Disk selection", "insets dialog, fillx, wrap " + drives.length, columns, "");
        ButtonGroup selection = new ButtonGroup();
        for (int i = 0; i < drives.length; i++) {
            int driveIndex = i;
            JToggleButton select = new JToggleButton(drives[i].name);
            select.setFont(FONT_MONOSPACED);
            selection.add(select);
            driveButtons[i] = select;
            select.addActionListener(event -> {
                viewedDrive = driveIndex;
                updateStatus();
            });
            drivePanel.add(select, "growx");
        }
        driveButtons[viewedDrive].setSelected(true);
        driveStatus = gui.labelBold("");
        drivePanel.add(driveStatus, "span, growx");

        JPanel flags = gui.section("Flags and settings", "insets dialog, wrap 2", "[][grow]", "");
        irq = addValue(flags, "IRQ");
        dmaChannel = addValue(flags, "DMA channel");
        selectedDrive = addValue(flags, "Drive select");
        status = addValue(flags, "Status");
        mask = addValue(flags, "Mask");
        sense = addValue(flags, "Sense");
        dma = addValue(flags, "DMA");
        resultBytes = addValue(flags, "Result bytes");

        JPanel position = gui.section("Position", "insets dialog, wrap 2", "[][grow]", "");
        cylinder = addValue(position, "Cylinder");
        head = addValue(position, "Head");
        sector = addValue(position, "Sector");
        nextImageSector = addValue(position, "Next image sector");

        imagePath = gui.textAreaReadOnly(3, 44);
        imagePath.setLineWrap(true);
        imagePath.setFont(FONT_MONOSPACED);
        imagePath.getAccessibleContext().setAccessibleName("Mounted image path");
        geometry = gui.label("");
        access = gui.labelBold(" ");
        JPanel image = gui.section("Mounted image", "insets dialog, fillx, wrap", "[grow]", "");
        image.add(gui.scrollPane(imagePath), "growx");
        image.add(geometry, "growx");
        image.add(access);

        JPanel content = gui.panel("insets dialog, fillx, wrap 2", "[grow][grow]", "");
        content.add(drivePanel, "span, growx");
        content.add(flags, "grow");
        content.add(position, "grow");
        content.add(image, "span, growx");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        content.add(close, "span, align right");
        updateStatus();
        return content;
    }

    private JLabel addValue(JPanel panel, String text) {
        JLabel label = gui.label(text);
        JLabel value = gui.label("");
        value.setFont(FONT_MONOSPACED);
        label.setLabelFor(value);
        panel.add(label);
        panel.add(value);
        return value;
    }

    private void updateStatus() {
        FixedDiskController.Status current = controller.status();
        for (int i = 0; i < drives.length; i++) {
            boolean active = current.busy && current.selectedDrive == i;
            JToggleButton button = driveButtons[i];
            Icon indicator = active ? DRIVE_ACTIVE : DRIVE_IDLE;
            if (button.getIcon() != indicator) {
                button.setIcon(indicator);
                button.setToolTipText(button.getText() + (active ? " active" : " idle"));
            }
        }
        DiskDrive drive = drives[viewedDrive];
        boolean active = current.busy && current.selectedDrive == viewedDrive;
        driveStatus.setText(drive.name + (active ? " active" : " idle"));
        irq.setText(Integer.toString(current.irq));
        dmaChannel.setText(Integer.toString(current.dmaChannel));
        selectedDrive.setText(Integer.toString(current.selectedDrive));
        status.setText(hex(current.status));
        mask.setText(hex(current.mask));
        sense.setText(hex(current.sense));
        dma.setText(current.pendingDma ? "Pending" : "Idle");
        resultBytes.setText(Integer.toString(current.resultBytes));

        cylinder.setText(Integer.toString(drive.cylinder()));
        head.setText(Integer.toString(drive.head()));
        sector.setText(Integer.toString(drive.sector()));
        nextImageSector.setText(Integer.toString(drive.nextSector()));
        String path = drive.mountedImage();
        String displayedPath = path.isEmpty() ? "No image mounted" : path;
        if (!displayedPath.equals(imagePath.getText())) {
            imagePath.setText(displayedPath);
            imagePath.setCaretPosition(0);
            imagePath.setToolTipText(path.isEmpty() ? null : path);
        }
        DiskGeometry disk = drive.geometry();
        geometry.setText(String.format("%s · %d cylinders, %d heads, %d sectors/track",
                disk, disk.cylinders, disk.heads, disk.sectorsPerTrack));
        String imageAccess = drive.isReadOnly() ? "Write-protected" : "Writable";
        access.setText(path.isEmpty() ? " " : imageAccess);
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            updateStatus();
            refresh.start();
        } else {
            refresh.stop();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        refresh.stop();
        super.dispose();
    }
}
