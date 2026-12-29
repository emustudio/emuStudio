/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window of the controller. One tab has drives with their images, which are mounted and unmounted there, and next to them
 * the state of the selected drive. The other one has registers of the controller.
 */
final class DrivesWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final int GROUP_GAP = 18;
    private static final int COLUMN_GAP = 48;
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final List<FileType> IMAGE_TYPES = List.of(
            new FileType("Disk images", "img", "dsk", "bin", "ima", "raw"));

    private final ApplicationApi applicationApi;
    private final FloppyController controller;
    private final DiskDrive[] drives;
    private final Window window;
    private final Table table;
    private final Button unmount;

    private final Label driveName;
    private final Label image;
    private final Label size;
    private final Label cylinder;
    private final Label head;
    private final Label sector;
    private final Lamp motor;

    private final Label mainStatus;
    private final Lamp ready;
    private final Lamp toCpu;
    private final Lamp nonDma;
    private final Lamp busy;
    private final Label output;
    private final Lamp[] motors;
    private final Lamp requestsEnabled;
    private final Lamp running;
    private final Label usedDrive;
    private final Label command;
    private final Label resultBytes;
    private final Label irq;
    private final Label dmaChannel;

    @GuardedBy("this")
    private int selectedDrive;
    private ScheduledExecutorService refreshing; // null if the window is closed; UI thread only

    DrivesWindow(String title, ApplicationApi applicationApi, FloppyController controller, DiskDrive[] drives) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.controller = Objects.requireNonNull(controller);
        this.drives = Objects.requireNonNull(drives);
        this.window = applicationApi.getGUI().window(title);

        Tabs tabs = window.tabs().grow();
        Panel drivesTab = tabs.tab("Drives");
        Toolbar toolbar = drivesTab.toolbar();
        toolbar.button("Mount...", () -> mount(getSelectedDrive()))
                .icon(DrivesWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a raw image of 160, 180, 320 or 360 KiB to the selected drive (or double-click the drive)");
        unmount = toolbar.button("Unmount", this::unmountSelected)
                .icon(DrivesWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the image from the selected drive");

        Split split = drivesTab.splitRow().ratio(0.6).grow();
        DriveTableModel model = new DriveTableModel(controller, drives,
                (drive, protect) -> selectMedia(drive, drive.mountedImage(), protect));
        table = split.first().table(model)
                .onEdit(model::edit)
                .wholeRows()
                .select(0, DriveTableModel.COLUMN_DRIVE)
                .grow();
        table.onSelect((row, column) -> selectDrive(row));
        table.onOpen((row, column) -> mount(drives[row]));

        Panel details = split.second().column();
        driveName = details.label("").style(Style.BOLD);
        image = details.label("").style(Style.MUTED).shorten();
        size = value(details, "Size");
        cylinder = value(details, "Cylinder");
        head = value(details, "Head");
        sector = value(details, "Sector");
        motor = details.lamp("Motor");

        Panel columns = tabs.tab("Controller").row().gap(COLUMN_GAP);
        Panel registers = columns.grid(2);
        mainStatus = register(registers, "Main status");
        ready = flag(registers, "Ready for a byte", "RQM, bit 7");
        toCpu = flag(registers, "Data to CPU", "DIO, bit 6");
        nonDma = flag(registers, "Transfer without DMA", "NDMA, bit 5");
        busy = flag(registers, "Busy", "CB, bit 4");
        registers.label(" ");
        registers.label(" ");
        output = register(registers, "Digital output");
        motors = new Lamp[drives.length];
        for (int i = drives.length - 1; i >= 0; i--) {
            motors[i] = flag(registers, "Motor " + drives[i].name, "bit " + (4 + i));
        }
        requestsEnabled = flag(registers, "IRQ and DMA enabled", "bit 3");
        running = flag(registers, "Not in reset", "bit 2");

        Panel right = columns.column().gap(GROUP_GAP);
        Panel operation = group(right, "Operation");
        usedDrive = value(operation, "Selected drive");
        command = value(operation, "Command");
        resultBytes = value(operation, "Unread result bytes");
        Panel lines = group(right, "Connection");
        irq = value(lines, "IRQ");
        dmaChannel = value(lines, "DMA channel");

        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh(); // before the window computes its size
        window.show();
        if (refreshing == null) {
            refreshing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "pc-floppy-status");
                thread.setDaemon(true);
                return thread;
            });
            refreshing.scheduleWithFixedDelay(this::refresh, REFRESH_MILLIS, REFRESH_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private void closed() {
        if (refreshing != null) {
            refreshing.shutdownNow();
            refreshing = null;
        }
    }

    private synchronized void refresh() {
        table.update();
        FloppyController.Status status = controller.snapshot(selectedDrive);
        showDrive(drives[selectedDrive], status);
        showController(status);
    }

    @GuardedBy("this")
    private void showDrive(DiskDrive drive, FloppyController.Status status) {
        Path mounted = drive.mountedImage();
        unmount.enabled(mounted != null);
        driveName.text("Drive " + drive.name);
        image.text(mounted == null ? "No image" : mounted.toString()).tooltip(mounted == null ? "" : mounted.toString());
        size.text(mounted == null ? "-" : drive.geometry().toString());
        cylinder.text(String.valueOf(status.cylinder));
        head.text(String.valueOf(status.head));
        sector.text(String.valueOf(status.sector));
        motor.on(status.motorOn(selectedDrive));
    }

    private void showController(FloppyController.Status status) {
        mainStatus.text(Numbers.formatHex(status.mainStatus, 8));
        ready.on(isSet(status.mainStatus, 7));
        toCpu.on(isSet(status.mainStatus, 6));
        nonDma.on(isSet(status.mainStatus, 5));
        busy.on(isSet(status.mainStatus, 4));

        output.text(Numbers.formatHex(status.outputRegister, 8));
        for (int i = 0; i < motors.length; i++) {
            motors[i].on(status.motorOn(i));
        }
        requestsEnabled.on(isSet(status.outputRegister, 3));
        running.on(isSet(status.outputRegister, 2));

        usedDrive.text(drives[status.driveSelect()].name);
        command.text(Numbers.formatHex(status.command, 8));
        resultBytes.text(String.valueOf(status.resultBytes));
        irq.text(String.valueOf(status.irq));
        dmaChannel.text(String.valueOf(status.dmaChannel));
    }

    private synchronized DiskDrive getSelectedDrive() {
        return drives[selectedDrive];
    }

    private void selectDrive(int row) {
        if (row >= 0) {
            synchronized (this) {
                selectedDrive = row;
            }
            refresh();
        }
    }

    private void mount(DiskDrive drive) {
        Path mounted = drive.mountedImage();
        applicationApi.getDialogs()
                .openFile(TITLE_MOUNT + " to drive " + drive.name, mounted == null ? null : mounted.getParent(), IMAGE_TYPES)
                .ifPresent(path -> selectMedia(drive, path, drive.isReadOnly()));
    }

    private void unmountSelected() {
        DiskDrive drive = getSelectedDrive();
        selectMedia(drive, null, drive.isReadOnly());
    }

    private void selectMedia(DiskDrive drive, Path path, boolean protect) {
        try {
            drive.selectMedia(path, protect);
        } catch (IOException e) {
            applicationApi.getDialogs().showError("Cannot mount " + path + ": " + e.getMessage(), TITLE_MOUNT);
        }
        refresh();
    }

    private static Panel group(Panel parent, String title) {
        Panel group = parent.column();
        group.label(title).style(Style.BOLD);
        return group;
    }

    private static Label value(Panel group, String name) {
        return group.row(name).label("").style(Style.MONOSPACE);
    }

    private static Label register(Panel grid, String name) {
        grid.label(name).style(Style.BOLD);
        return grid.label("").style(Style.MONOSPACE);
    }

    private static Lamp flag(Panel grid, String name, String bit) {
        Lamp lamp = grid.lamp(name);
        grid.label(bit).style(Style.MUTED);
        return lamp;
    }

    private static boolean isSet(int register, int bit) {
        return ((register >>> bit) & 1) != 0;
    }
}
