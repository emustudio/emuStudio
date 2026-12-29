/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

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
    private final FixedDiskController controller;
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
    private final Lamp active;

    private final Label status;
    private final Lamp interrupt;
    private final Lamp busy;
    private final Lamp commandByte;
    private final Lamp toCpu;
    private final Lamp ready;
    private final Label mask;
    private final Lamp irqEnabled;
    private final Lamp dmaEnabled;
    private final Label usedDrive;
    private final Label sense;
    private final Label resultBytes;
    private final Label irq;
    private final Label dmaChannel;

    @GuardedBy("this")
    private int selectedDrive;
    private ScheduledExecutorService refreshing; // null if the window is closed; UI thread only

    DrivesWindow(String title, ApplicationApi applicationApi, FixedDiskController controller, DiskDrive[] drives) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.controller = Objects.requireNonNull(controller);
        this.drives = Objects.requireNonNull(drives);
        this.window = applicationApi.getGUI().window(title);

        if (!controller.isInstalled()) {
            window.label("Not installed (set the option ROM)").style(Style.ERROR);
        }
        Tabs tabs = window.tabs().grow();
        Panel drivesTab = tabs.tab("Drives");
        Toolbar toolbar = drivesTab.toolbar();
        toolbar.button("Mount...", () -> mount(getSelectedDrive()))
                .icon(DrivesWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a raw image of 5, 10, 15 or 25 MB to the selected drive (or double-click the drive)");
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
        active = details.lamp("Busy");

        Panel columns = tabs.tab("Controller").row().gap(COLUMN_GAP);
        Panel registers = columns.grid(2);
        status = register(registers, "Status");
        interrupt = flag(registers, "Interrupt", "IRQ, bit 5");
        busy = flag(registers, "Busy", "BUSY, bit 3");
        commandByte = flag(registers, "Command or result", "C/D, bit 2");
        toCpu = flag(registers, "Data to CPU", "I/O, bit 1");
        ready = flag(registers, "Ready for a byte", "REQ, bit 0");
        registers.label(" ");
        registers.label(" ");
        mask = register(registers, "DMA and IRQ mask");
        irqEnabled = flag(registers, "IRQ enabled", "bit 1");
        dmaEnabled = flag(registers, "DMA enabled", "bit 0");

        Panel right = columns.column().gap(GROUP_GAP);
        Panel operation = group(right, "Operation");
        usedDrive = value(operation, "Selected drive");
        sense = value(operation, "Sense");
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
                Thread thread = new Thread(runnable, "pc-disk-status");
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
        FixedDiskController.Status current = controller.status();
        showDrive(drives[selectedDrive], current);
        showController(current);
    }

    @GuardedBy("this")
    private void showDrive(DiskDrive drive, FixedDiskController.Status current) {
        Path mounted = drive.mountedImage();
        unmount.enabled(mounted != null);
        driveName.text(drive.name);
        image.text(mounted == null ? "No image" : mounted.toString()).tooltip(mounted == null ? "" : mounted.toString());
        size.text(mounted == null ? "-" : drive.geometry().toString());
        cylinder.text(String.valueOf(drive.cylinder()));
        head.text(String.valueOf(drive.head()));
        sector.text(String.valueOf(drive.sector()));
        active.on(current.isBusy(selectedDrive));
    }

    private void showController(FixedDiskController.Status current) {
        status.text(Numbers.formatHex(current.status, 8));
        interrupt.on(isSet(current.status, 5));
        busy.on(isSet(current.status, 3));
        commandByte.on(isSet(current.status, 2));
        toCpu.on(isSet(current.status, 1));
        ready.on(isSet(current.status, 0));

        mask.text(Numbers.formatHex(current.mask, 8));
        irqEnabled.on(isSet(current.mask, 1));
        dmaEnabled.on(isSet(current.mask, 0));

        usedDrive.text(String.valueOf(current.selectedDrive));
        sense.text(Numbers.formatHex(current.sense, 8));
        resultBytes.text(String.valueOf(current.resultBytes));
        irq.text(String.valueOf(current.irq));
        dmaChannel.text(current.dmaChannel + (current.pendingDma ? " (pending)" : ""));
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
                .openFile(TITLE_MOUNT + " to " + drive.name, mounted == null ? null : mounted.getParent(), IMAGE_TYPES)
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
