/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Window of the controller. One tab has drives with their images, which are mounted and unmounted there, and files of
 * the selected drive. The other one has the status of the drive which the computer uses, and options which take effect
 * at once.
 */
@ThreadSafe
public class DiskWindow {
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final String TITLE_CREATE = "New CP/M disk image";
    private static final List<Integer> VECTORS = List.of(0, 1, 2, 3, 4, 5, 6, 7);
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk", "DSK"));

    private final DiskController controller;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;
    private final Button unmount;
    private final Toggle writeProtection;
    private final CpmFilesSection cpmFiles;
    private final TextField currentDrive;
    private final TextField status1;
    private final TextField status2;
    private final Lamp readData;
    private final Lamp track0;
    private final Lamp interruptsEnabled;
    private final Lamp headLoaded;
    private final Lamp headMovable;
    private final Lamp writeReady;

    private int selectedDrive; // UI thread only
    @GuardedBy("this")
    private int shownDrive = -2;
    @GuardedBy("this")
    private int shownStatus1 = -1;
    @GuardedBy("this")
    private int shownStatus2 = -1;
    @GuardedBy("this")
    private boolean shownInterrupts;

    public DiskWindow(GUI gui, Dialogs dialogs, String title, DiskController controller, FloppySettings settings,
                      CpmFormatCatalog catalog) {
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Tabs tabs = window.tabs().grow();
        Panel drivesTab = tabs.tab("Drives");
        Toolbar toolbar = drivesTab.toolbar();
        toolbar.button("Mount...", this::mountSelected)
                .icon(DiskWindow.class.getResource("icons/mount.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Mount a disk image to the selected drive (or double-click the drive)");
        unmount = toolbar.button("Unmount", this::umountSelected)
                .icon(DiskWindow.class.getResource("icons/unmount.svg"))
                .tooltip("Unmount the image from the selected drive");
        toolbar.button("New CP/M image...", this::createImage)
                .icon(DiskWindow.class.getResource("icons/new-disk.svg"))
                .tooltip("Create an image with an empty CP/M file system and mount it to the selected drive. The CP/M "
                        + "format of the drive is used.");

        Split split = drivesTab.splitColumn().ratio(0.5).grow();
        Panel drives = split.first();
        this.table = drives.table(new DriveTableModel(controller, settings, catalog, () -> selectDrive(selectedDrive)))
                .wholeRows()
                .select(selectedDrive, DriveTableModel.COLUMN_DRIVE)
                .grow()
                .tooltip((controller.getType() == ControllerType.DCDD
                        ? "Sector size, sectors per track and CP/M format can be edited."
                        : "CP/M format can be edited.") + " An empty CP/M format means "
                        + "the first format with the geometry of the drive; the formats are used only to access files on the image.");
        table.onSelect((row, column) -> selectDrive(row));
        table.onOpen((row, column) -> mount(row));
        writeProtection = drives.toggle("Write protection of the selected drive")
                .tooltip("The image cannot be changed; data written by the computer are ignored")
                .onChange(this::setWriteProtected);
        cpmFiles = new CpmFilesSection(split.second().section("CP/M files").grow(), dialogs, settings, catalog,
                controller.getDrive(selectedDrive));

        Panel controllerTab = tabs.tab("Controller");
        Section status = controllerTab.section("Drive used by the computer");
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

        Section options = controllerTab.section("Options");
        options.textField("CPU ports").length(40).editable(false).text("status " + Numbers.formatHex(settings.getStatusPort(), 8)
                + ", control " + Numbers.formatHex(settings.getControlPort(), 8)
                + ", data " + Numbers.formatHex(settings.getDataPort(), 8));
        Toggle interruptsSupported = options.toggle("Interrupts supported").on(settings.isInterruptsSupported());
        Choice<Integer> interruptVector = options.choice("Interrupt", VECTORS)
                .format(vector -> "RST " + vector)
                .select(settings.getInterruptVector())
                .onChange(settings::setInterruptVector)
                .enabled(settings.isInterruptsSupported());
        interruptsSupported.onChange(supported -> {
            settings.setInterruptsSupported(supported);
            interruptVector.enabled(supported);
        });

        controller.setChangeListener(this::update);
        update();
    }

    public void show() {
        selectDrive(selectedDrive); // before the window computes its size
        window.show();
    }

    private void update() {
        table.update();

        Optional<Drive> drive = controller.getCurrentDrive();
        int driveIndex = drive.map(Drive::getIndex).orElse(-1);
        int port1 = drive.map(d -> d.getPort1status() & 0xFF).orElse(controller.getType().noDriveStatus1 & 0xFF);
        int port2 = drive.map(d -> d.getPort2status() & 0xFF).orElse(controller.getType().noDriveStatus2 & 0xFF);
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

    private void selectDrive(int row) {
        if (row >= 0) {
            selectedDrive = row;
            Drive drive = controller.getDrive(row);
            unmount.enabled(drive.isMounted());
            writeProtection.on(drive.isWriteProtected());
            cpmFiles.show(drive);
        }
    }

    private void setWriteProtected(boolean writeProtected) {
        controller.setWriteProtected(selectedDrive, writeProtected);
        selectDrive(selectedDrive);
    }

    private void mountSelected() {
        mount(selectedDrive);
    }

    private void umountSelected() {
        controller.umount(selectedDrive);
        selectDrive(selectedDrive);
    }

    private void createImage() {
        int row = selectedDrive;
        Optional<CpmFormat> format = cpmFiles.getFormat();
        if (format.isEmpty()) {
            dialogs.showError("Drive " + controller.getDrive(row).getLetter()
                    + " has no known CP/M format; enter one in the column \"CP/M format\"", TITLE_CREATE);
            return;
        }
        dialogs.saveFile(TITLE_CREATE + " (" + format.get().id + ")", getDirectory(row), IMAGE_TYPES).ifPresent(image -> {
            try {
                DriveIO.format(image, format.get());
            } catch (FileAlreadyExistsException e) {
                dialogs.showError("Cannot create " + image + ": the file already exists", TITLE_CREATE);
                return;
            } catch (IOException | IllegalArgumentException e) {
                dialogs.showError("Cannot create " + image + ": " + e.getMessage(), TITLE_CREATE);
                return;
            }
            mount(row, image);
        });
    }

    private void mount(int row) {
        dialogs.openFile(TITLE_MOUNT + " to drive " + controller.getDrive(row).getLetter(), getDirectory(row), IMAGE_TYPES)
                .ifPresent(image -> mount(row, image));
    }

    private void mount(int row, Path image) {
        try {
            controller.mount(row, image);
        } catch (IOException e) {
            dialogs.showError("Cannot mount " + image + ": " + e.getMessage(), TITLE_MOUNT);
        }
        selectDrive(row);
    }

    private Path getDirectory(int row) {
        return controller.getDrive(row).getImage().map(Path::toAbsolutePath).map(Path::getParent).orElse(null);
    }

    private static boolean isActive(int status, int bit) {
        return ((status >>> bit) & 1) == 0;
    }
}
