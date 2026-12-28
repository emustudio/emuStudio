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
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88dcdd.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88dcdd.DcddSettings;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Window of the controller: drives with their images, the status of the current drive and options which take effect
 * at once. Images are mounted and unmounted here.
 */
@ThreadSafe
public class DiskWindow {
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final List<Integer> VECTORS = List.of(0, 1, 2, 3, 4, 5, 6, 7);
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk", "DSK"));

    private final DiskController controller;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;
    private final TextField currentDrive;
    private final TextField status1;
    private final TextField status2;
    private final Lamp readData;
    private final Lamp track0;
    private final Lamp interruptsEnabled;
    private final Lamp headLoaded;
    private final Lamp headMovable;
    private final Lamp writeReady;

    @GuardedBy("this")
    private int shownDrive = -2;
    @GuardedBy("this")
    private int shownStatus1 = -1;
    @GuardedBy("this")
    private int shownStatus2 = -1;
    @GuardedBy("this")
    private boolean shownInterrupts;

    public DiskWindow(GUI gui, Dialogs dialogs, String title, DiskController controller, DcddSettings settings,
                      CpmFormatCatalog catalog) {
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", this::mountSelected)
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a disk image to the selected drive (or double-click the drive)");
        toolbar.button("Unmount", this::umountSelected)
                .tooltip("Unmount the image from the selected drive");

        this.table = window.table(new DriveTableModel(controller, settings, catalog))
                .grow()
                .tooltip("Sector size, sectors per track and CP/M format can be edited. An empty CP/M format means "
                        + "the first format with the geometry of the drive; the formats are used only to load programs.");
        table.onOpen((row, column) -> mount(row));

        Section status = window.section("Current drive");
        Panel statusRow = status.row();
        currentDrive = statusRow.textField("Drive").length(5).editable(false);
        status1 = statusRow.textField("Status 1").length(10).editable(false);
        status2 = statusRow.textField("Status 2").length(10).editable(false);
        Panel lampRow = status.row();
        readData = lampRow.lamp("Read data (R)");
        track0 = lampRow.lamp("Track 0 (Z)");
        interruptsEnabled = lampRow.lamp("Interrupts (I)");
        headLoaded = lampRow.lamp("Head loaded (H)");
        headMovable = lampRow.lamp("Head movable (M)");
        writeReady = lampRow.lamp("Write ready (W)");

        Section options = window.section("Options");
        options.textField("CPU ports").editable(false).text("status " + Numbers.formatHex(settings.getStatusPort(), 8)
                + ", control " + Numbers.formatHex(settings.getControlPort(), 8)
                + ", data " + Numbers.formatHex(settings.getDataPort(), 8));
        options.toggle("Interrupts supported").on(settings.isInterruptsSupported())
                .onChange(settings::setInterruptsSupported);
        options.choice("Interrupt", VECTORS).format(vector -> "RST " + vector).select(settings.getInterruptVector())
                .onChange(settings::setInterruptVector);

        controller.setChangeListener(this::update);
        update();
    }

    public void show() {
        window.show();
    }

    private void update() {
        table.update();

        Optional<Drive> drive = controller.getCurrentDrive();
        int driveIndex = drive.map(Drive::getIndex).orElse(-1);
        int port1 = drive.map(d -> d.getPort1status() & 0xFF).orElse(Drive.DEAD_DRIVE & 0xFF);
        int port2 = drive.map(d -> d.getPort2status() & 0xFF).orElse(Drive.SECTOR0 & 0xFF);
        boolean interrupts = drive.map(Drive::isInterruptsEnabled).orElse(false);
        synchronized (this) {
            if (driveIndex == shownDrive && port1 == shownStatus1 && port2 == shownStatus2 && interrupts == shownInterrupts) {
                return;
            }
            shownDrive = driveIndex;
            shownStatus1 = port1;
            shownStatus2 = port2;
            shownInterrupts = interrupts;

            currentDrive.text(drive.map(d -> String.valueOf(d.getLetter())).orElse("none"));
            status1.text(Numbers.formatBinary(port1, 8, 4));
            status2.text(Numbers.formatBinary(port2, 8, 4));
            readData.on(isActive(port1, 7));
            track0.on(isActive(port1, 6));
            interruptsEnabled.on(interrupts);
            headLoaded.on(isActive(port1, 2));
            headMovable.on(isActive(port1, 1));
            writeReady.on(isActive(port1, 0));
        }
    }

    private void mountSelected() {
        mount(Math.max(0, table.getSelectedRow()));
    }

    private void umountSelected() {
        int row = table.getSelectedRow();
        if (row >= 0) {
            controller.umount(row);
        }
    }

    private void mount(int row) {
        Path directory = controller.getDrive(row).getImage().map(Path::toAbsolutePath).map(Path::getParent).orElse(null);
        dialogs.openFile(TITLE_MOUNT + " to drive " + controller.getDrive(row).getLetter(), directory, IMAGE_TYPES)
                .ifPresent(image -> {
                    try {
                        controller.mount(row, image);
                    } catch (IOException e) {
                        dialogs.showError("Cannot mount " + image + ": " + e.getMessage(), TITLE_MOUNT);
                    }
                });
    }

    private static boolean isActive(int status, int bit) {
        return ((status >>> bit) & 1) == 0;
    }
}
