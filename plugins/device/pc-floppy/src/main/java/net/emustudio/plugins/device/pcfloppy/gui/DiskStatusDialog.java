/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcfloppy.DiskDrive;
import net.emustudio.plugins.device.pcfloppy.DiskGeometry;

import javax.swing.*;
import java.util.function.IntFunction;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

/**
 * Common status window for PC disk controllers.
 */
public abstract class DiskStatusDialog extends DialogBase {
    private static final Icon DRIVE_ACTIVE = GUI.loadIcon("icons/green-indicator.png", DiskStatusDialog.class);
    private static final Icon DRIVE_IDLE = GUI.loadIcon("icons/red-indicator.png", DiskStatusDialog.class);

    private final GUI gui;
    private final IntFunction<String> driveName;
    private final DiskDrive[] drives;
    private final JToggleButton[] driveButtons;
    private final Timer refresh = new Timer(150, event -> updateStatus());
    private final JLabel driveStatus;
    private final JTextArea imagePath;
    private final JLabel geometry;
    private final JLabel access;
    private JLabel cylinder;
    private JLabel head;
    private JLabel sector;
    private JLabel nextImageSector;
    private int viewedDrive;

    protected DiskStatusDialog(JFrame parent, String title, GUI gui, IntFunction<String> driveName, DiskDrive... drives) {
        super(parent, title, false);
        this.gui = gui;
        this.driveName = driveName;
        this.drives = drives;
        driveButtons = new JToggleButton[drives.length];
        driveStatus = gui.labelBold("");
        geometry = gui.label("");
        access = gui.labelBold(" ");
        imagePath = gui.textAreaReadOnly(3, 44);
        imagePath.setLineWrap(true);
        imagePath.setFont(FONT_MONOSPACED);
        imagePath.getAccessibleContext().setAccessibleName("Mounted image path");
    }

    @Override
    protected final JComponent initializeComponents() {
        String columns = "[sg drives,grow]".repeat(drives.length);
        JPanel drivePanel = gui.section("Disk selection", "insets dialog, fillx, wrap " + drives.length, columns, "");
        ButtonGroup selection = new ButtonGroup();
        for (int i = 0; i < drives.length; i++) {
            int driveIndex = i;
            JToggleButton select = new JToggleButton(driveName.apply(i));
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
        drivePanel.add(driveStatus, "span, growx");

        JPanel flags = gui.section("Flags and settings", "insets dialog, wrap 2", "[][grow]", "");
        addFlags(flags);

        JPanel position = gui.section("Position", "insets dialog, wrap 2", "[][grow]", "");
        cylinder = addValue(position, "Cylinder");
        head = addValue(position, "Head");
        sector = addValue(position, "Sector");
        nextImageSector = addValue(position, "Next image sector");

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

    protected abstract void addFlags(JPanel flags);

    protected abstract void updateControllerStatus(int viewedDrive);

    protected final void setDriveActive(int index, boolean active) {
        JToggleButton button = driveButtons[index];
        Icon indicator = active ? DRIVE_ACTIVE : DRIVE_IDLE;
        if (button.getIcon() != indicator) {
            button.setIcon(indicator);
            button.setToolTipText(button.getText() + (active ? " active" : " idle"));
        }
    }

    protected final void setDriveStatus(String status) {
        driveStatus.setText(status);
    }

    protected final void setPosition(int cylinder, int head, int sector) {
        this.cylinder.setText(Integer.toString(cylinder));
        this.head.setText(Integer.toString(head));
        this.sector.setText(Integer.toString(sector));
    }

    private void updateStatus() {
        updateControllerStatus(viewedDrive);
        DiskDrive drive = drives[viewedDrive];
        nextImageSector.setText(Integer.toString(drive.nextSector()));
        String path = drive.mountedImage();
        String displayedPath = path.isEmpty() ? "No image mounted" : path;
        if (!displayedPath.equals(imagePath.getText())) {
            imagePath.setText(displayedPath);
            imagePath.setCaretPosition(0);
            imagePath.setToolTipText(path.isEmpty() ? null : path);
        }
        DiskGeometry disk = drive.geometry();
        geometry.setText(String.format("%s · %d cylinders, %d %s, %d sectors/track", disk, disk.cylinders(),
                disk.heads(), disk.heads() == 1 ? "head" : "heads", disk.sectorsPerTrack()));
        String imageAccess = drive.isReadOnly() ? "Write-protected" : "Writable";
        access.setText(path.isEmpty() ? " " : imageAccess);
    }

    protected final JLabel addValue(JPanel panel, String text) {
        JLabel label = gui.label(text);
        JLabel value = gui.label("");
        value.setFont(FONT_MONOSPACED);
        label.setLabelFor(value);
        panel.add(label);
        panel.add(value);
        return value;
    }

    protected static String hex(int value) {
        return String.format("%02Xh", value);
    }

    @Override
    public final void setVisible(boolean visible) {
        if (visible) {
            updateStatus();
            refresh.start();
        } else {
            refresh.stop();
        }
        super.setVisible(visible);
    }

    @Override
    public final void dispose() {
        refresh.stop();
        super.dispose();
    }
}
