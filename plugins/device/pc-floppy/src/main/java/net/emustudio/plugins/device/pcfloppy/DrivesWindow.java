/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the drives, where disk images are mounted and unmounted. It shows what the drives and controller are doing.
 */
final class DrivesWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final List<FileType> IMAGE_TYPES = List.of(
            new FileType("Disk images", "img", "dsk", "bin", "ima", "raw"));

    private final ApplicationApi applicationApi;
    private final FloppyController controller;
    private final Window window;
    private final List<DriveSection> drives = new ArrayList<>();
    private final Label registers;
    private ScheduledExecutorService refreshing; // null if the window is closed

    DrivesWindow(String title, ApplicationApi applicationApi, FloppyController controller, DiskDrive[] drives) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.controller = Objects.requireNonNull(controller);
        this.window = applicationApi.getGUI().window(title);
        for (int i = 0; i < drives.length; i++) {
            this.drives.add(new DriveSection(drives[i], i));
        }
        this.registers = window.section("Controller").label("").style(Style.MONOSPACE);
        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh();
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

    private void refresh() {
        FloppyController.Status status = controller.snapshot(0);
        registers.text("Status " + Numbers.formatHex(status.mainStatus, 8)
                + "  Output " + Numbers.formatHex(status.outputRegister, 8)
                + "  Command " + Numbers.formatHex(status.command, 8)
                + "  Results " + status.resultBytes
                + "  IRQ " + status.irq + "  DMA " + status.dmaChannel);
        drives.forEach(drive -> drive.update(controller.snapshot(drive.index)));
    }

    private final class DriveSection {
        private final DiskDrive drive;
        private final int index;
        private final Label image;
        private final Button unmount;
        private final Toggle readOnly;
        private final Lamp active;
        private final Label position;

        DriveSection(DiskDrive drive, int index) {
            this.drive = drive;
            this.index = index;
            Section section = window.section("Drive " + drive.name);
            Panel media = section.row("Image");
            image = media.label("").shorten().grow();
            media.button("Mount...", this::mount).tooltip("Mount a raw image of 160, 180, 320 or 360 KiB");
            unmount = media.button("Unmount", () -> select(null, drive.isReadOnly()));
            Panel state = section.row();
            readOnly = state.toggle("Write-protected")
                    .onChange(protect -> select(drive.mountedImage(), protect));
            active = state.lamp("Motor");
            position = state.label("");
        }

        private void mount() {
            Path mounted = drive.mountedImage();
            applicationApi.getDialogs()
                    .openFile(TITLE_MOUNT, mounted == null ? null : mounted.getParent(), IMAGE_TYPES)
                    .ifPresent(path -> select(path, drive.isReadOnly()));
        }

        private void select(Path path, boolean protect) {
            try {
                drive.selectMedia(path, protect);
            } catch (IOException e) {
                applicationApi.getDialogs().showError("Cannot mount " + path + ": " + e.getMessage(), TITLE_MOUNT);
            }
            refresh();
        }

        void update(FloppyController.Status status) {
            Path mounted = drive.mountedImage();
            image.text(mounted == null ? "none" : mounted.getFileName().toString())
                    .tooltip(mounted == null ? "" : mounted.toString());
            unmount.enabled(mounted != null);
            readOnly.on(drive.isReadOnly());
            active.on(status.motorOn(index));
            position.text((mounted == null ? "Empty" : drive.geometry().toString()) + ", cylinder " + status.cylinder
                    + ", head " + status.head + ", sector " + status.sector);
        }
    }
}
