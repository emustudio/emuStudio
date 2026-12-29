/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.zxspectrum.beta128.BetaController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Window with the drive A, where a disk image is mounted and unmounted.
 */
public class DiskWindow {
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("TR-DOS disk images", "trd", "TRD"));

    private final ApplicationApi applicationApi;
    private final BetaController controller;
    private final Consumer<Path> onImageChange;
    private final Window window;
    private final Button unmount;
    private final Label image;
    private final TextField status;

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi emuStudio API
     * @param controller     disk controller
     * @param onImageChange  called when the user mounts an image, or with null when he unmounts it
     */
    public DiskWindow(String title, ApplicationApi applicationApi, BetaController controller,
                      Consumer<Path> onImageChange) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.controller = Objects.requireNonNull(controller);
        this.onImageChange = Objects.requireNonNull(onImageChange);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Mount...", this::mount)
                .icon(DiskWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a TRD disk image");
        unmount = toolbar.button("Unmount", this::unmount)
                .icon(DiskWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the disk image");

        Section drive = window.section("Drive A");
        image = drive.row("Image").label("").shorten().grow();
        status = drive.textField("Status").length(40).editable(false);
        update();
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    private void update() {
        Optional<Path> path = controller.getImage();
        image.text(path.map(Path::getFileName).map(Path::toString).orElse("none"))
                .tooltip(path.map(Path::toString).orElse(""));
        status.text(path.isEmpty() ? "Empty" : controller.isWriteProtected() ? "Write-protected" : "Writable");
        unmount.enabled(path.isPresent());
    }

    private void mount() {
        Path directory = controller.getImage().map(Path::getParent).orElse(null);
        applicationApi.getDialogs().openFile(TITLE_MOUNT, directory, IMAGE_TYPES).ifPresent(path -> {
            try {
                controller.mount(path);
                onImageChange.accept(path);
            } catch (IOException e) {
                showError("Cannot mount " + path + ": " + e.getMessage());
            }
            update();
        });
    }

    private void unmount() {
        try {
            controller.eject();
        } catch (IOException e) {
            showError("The disk image was not closed properly: " + e.getMessage());
        }
        onImageChange.accept(null);
        update();
    }

    private void showError(String message) {
        applicationApi.getDialogs().showError(message, TITLE_MOUNT);
    }
}
