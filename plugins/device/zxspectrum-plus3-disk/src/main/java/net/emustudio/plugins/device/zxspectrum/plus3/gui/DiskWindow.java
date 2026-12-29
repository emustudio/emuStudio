/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.zxspectrum.plus3.DskImage;
import net.emustudio.plugins.device.zxspectrum.plus3.FloppyController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Window with the drive, where a disk image is mounted and unmounted. It shows what the drive is doing.
 */
public class DiskWindow {
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final List<FileType> IMAGE_TYPES = List.of(
            new FileType("Disk images", "dsk", "DSK", "edsk", "EDSK"));

    private final ApplicationApi applicationApi;
    private final FloppyController controller;
    private final Consumer<Path> onImageChange;
    private final Window window;
    private final Button unmount;
    private final Label image;
    private final TextField format;
    private final TextField cylinder;
    private final Lamp motor;

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi emuStudio API
     * @param controller     disk controller
     * @param onImageChange  called when the user mounts an image, or with null when he unmounts it
     */
    public DiskWindow(String title, ApplicationApi applicationApi, FloppyController controller,
                      Consumer<Path> onImageChange) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.controller = Objects.requireNonNull(controller);
        this.onImageChange = Objects.requireNonNull(onImageChange);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", this::mount)
                .icon(DiskWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a standard or extended DSK disk image");
        unmount = toolbar.button("Unmount", this::unmount)
                .icon(DiskWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the disk image");

        Section drive = window.section("Drive A");
        image = drive.row("Image").label("").shorten().grow();
        format = drive.textField("Format").length(40).editable(false);
        Panel activity = drive.row();
        cylinder = activity.textField("Cylinder").length(4).editable(false);
        motor = activity.lamp("Motor");

        controller.setChangeListener(this::update);
        update();
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    private void update() {
        DskImage mounted = controller.getImage();
        image.text(mounted == null ? "none" : mounted.path.getFileName().toString())
                .tooltip(mounted == null ? "" : mounted.path.toString());
        format.text(mounted == null ? "Empty"
                : (mounted.extended ? "Extended DSK" : "Standard DSK") + ", write-protected");
        unmount.enabled(mounted != null);
        cylinder.text(String.valueOf(controller.getCylinder()));
        motor.on(controller.isMotorOn());
    }

    private void mount() {
        DskImage mounted = controller.getImage();
        Path directory = mounted == null ? null : mounted.path.toAbsolutePath().getParent();
        applicationApi.getDialogs().openFile(TITLE_MOUNT, directory, IMAGE_TYPES).ifPresent(path -> {
            try {
                controller.mount(DskImage.open(path));
                onImageChange.accept(path);
            } catch (IOException e) {
                applicationApi.getDialogs().showError("Cannot mount " + path + ": " + e.getMessage(), TITLE_MOUNT);
            }
        });
    }

    private void unmount() {
        controller.mount(null);
        onImageChange.accept(null);
    }
}
