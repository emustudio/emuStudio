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
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Tabs;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Window of the controller. One tab has drives with their images, which are mounted and unmounted there, and next to them
 * settings and files of the selected drive. The other one has the status of the drive which the computer uses, and
 * options which take effect at once.
 */
@ThreadSafe
public class DiskWindow {
    private static final String TITLE_MOUNT = "Mount disk image";
    private static final String TITLE_CREATE = "New CP/M disk image";
    private static final List<Integer> VECTORS = List.of(0, 1, 2, 3, 4, 5, 6, 7);
    private static final int GROUP_GAP = 18;
    private static final int COLUMN_GAP = 48;
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Disk images", "dsk", "DSK"));

    private final DiskController controller;
    private final Dialogs dialogs;
    private final DriveFormats formats;
    private final Window window;
    private final Table table;
    private final Button unmount;
    private final List<DriveDetails> driveDetails = new ArrayList<>();
    private final CpmFilesSection cpmFiles;
    private final Label currentDrive;
    private final Label track;
    private final Label sector;
    private final Label offset;
    private final Label status1;
    private final Label status2;
    private final Lamp readData;
    private final Lamp track0;
    private final Lamp interruptsEnabled;
    private final Lamp headLoaded;
    private final Lamp headMovable;
    private final Lamp writeReady;
    private final Lamp sectorTrue;

    private int selectedDrive; // UI thread only
    @GuardedBy("this")
    private int shownDrive = -2;
    @GuardedBy("this")
    private int shownStatus1 = -1;
    @GuardedBy("this")
    private int shownStatus2 = -1;
    @GuardedBy("this")
    private int shownTrack = -2;
    @GuardedBy("this")
    private int shownSector = -2;
    @GuardedBy("this")
    private int shownOffset = -2;

    public DiskWindow(GUI gui, Dialogs dialogs, String title, DiskController controller, FloppySettings settings,
                      CpmFormatCatalog catalog) {
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.formats = new DriveFormats(settings, catalog);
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

        Split split = drivesTab.splitRow().ratio(0.4).grow();
        DriveTableModel model = new DriveTableModel(controller, this::refreshSelectedDrive);
        table = split.first().table(model)
                .onEdit(model::edit)
                .wholeRows()
                .select(selectedDrive, DriveTableModel.COLUMN_DRIVE)
                .grow();
        table.onSelect((row, column) -> selectDrive(row));
        table.onOpen((row, column) -> mount(row));

        Panel selected = split.second().column().gap(GROUP_GAP).grow();
        Panel details = selected.stack();
        for (Drive drive : controller.getDrives()) {
            driveDetails.add(new DriveDetails(details.column(), controller, drive, formats, this::refreshSelectedDrive));
        }
        cpmFiles = new CpmFilesSection(selected.column().grow(), dialogs, formats, controller.getDrive(selectedDrive));

        Panel columns = tabs.tab("Controller").row().gap(COLUMN_GAP);
        Panel left = columns.column().gap(GROUP_GAP);
        Panel head = group(left, "Drive used by the computer");
        currentDrive = value(head, "Drive");
        track = value(head, "Track");
        sector = value(head, "Sector");
        offset = value(head, "Offset");

        Panel flags = left.grid(2);
        status1 = register(flags, "Status 1");
        readData = flag(flags, "Read data", "R, bit 7");
        track0 = flag(flags, "Track 0", "Z, bit 6");
        interruptsEnabled = flag(flags, "Interrupts", "I, bit 5");
        headLoaded = flag(flags, "Head loaded", "H, bit 2");
        headMovable = flag(flags, "Head movable", "M, bit 1");
        writeReady = flag(flags, "Write ready", "W, bit 0");
        flags.label(" ");
        flags.label(" ");
        status2 = register(flags, "Status 2");
        sectorTrue = flag(flags, "Sector true", "T, bit 0");

        Panel right = columns.column().gap(GROUP_GAP);
        Panel interrupt = group(right, "Interrupts").row();
        Toggle interruptsSupported = interrupt.toggle("Send interrupt")
                .tooltip("The controller interrupts the CPU at each sector, if the program enables it")
                .on(settings.isInterruptsSupported());
        Choice<Integer> interruptVector = interrupt.choice("", VECTORS)
                .format(vector -> "RST " + vector)
                .tooltip("Instruction sent to the CPU")
                .select(settings.getInterruptVector())
                .onChange(settings::setInterruptVector)
                .enabled(settings.isInterruptsSupported());
        interruptsSupported.onChange(supported -> {
            settings.setInterruptsSupported(supported);
            interruptVector.enabled(supported);
        });
        Panel ports = group(right, "CPU ports");
        value(ports, "Status").text(Numbers.formatHex(settings.getStatusPort(), 8));
        value(ports, "Control").text(Numbers.formatHex(settings.getControlPort(), 8));
        value(ports, "Data").text(Numbers.formatHex(settings.getDataPort(), 8));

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
        int port1 = drive.map(d -> d.getPort1status() & 0xFF).orElse(ControllerType.NO_DRIVE_STATUS & 0xFF);
        int port2 = drive.map(d -> d.getPort2status() & 0xFF).orElse(ControllerType.NO_DRIVE_STATUS & 0xFF);
        int newTrack = drive.map(Drive::getTrack).orElse(-1);
        int newSector = drive.map(Drive::getSector).orElse(-1);
        int newOffset = drive.map(Drive::getOffset).orElse(-1);
        synchronized (this) {
            if (newTrack != shownTrack) {
                shownTrack = newTrack;
                track.text(formatPosition(newTrack));
            }
            if (newSector != shownSector) {
                shownSector = newSector;
                sector.text(formatPosition(newSector));
            }
            if (newOffset != shownOffset) {
                shownOffset = newOffset;
                offset.text(formatPosition(newOffset));
            }
            if (driveIndex == shownDrive && port1 == shownStatus1 && port2 == shownStatus2) {
                return;
            }
            shownDrive = driveIndex;
            shownStatus1 = port1;
            shownStatus2 = port2;

            currentDrive.text(drive.map(d -> String.valueOf(d.getLetter())).orElse("none"));
            status1.text(Numbers.formatBinary(port1, 8, 4));
            status2.text(Numbers.formatBinary(port2, 8, 4));
            readData.on(isActive(port1, 7));
            track0.on(isActive(port1, 6));
            interruptsEnabled.on(isActive(port1, 5));
            headLoaded.on(isActive(port1, 2));
            headMovable.on(isActive(port1, 1));
            writeReady.on(isActive(port1, 0));
            sectorTrue.on(isActive(port2, 0));
        }
    }

    private void selectDrive(int row) {
        if (row >= 0) {
            selectedDrive = row;
            Drive drive = controller.getDrive(row);
            unmount.enabled(drive.isMounted());
            for (int i = 0; i < driveDetails.size(); i++) {
                driveDetails.get(i).visible(i == row);
            }
            driveDetails.get(row).update();
            cpmFiles.show(drive);
        }
    }

    private void refreshSelectedDrive() {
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
        Optional<CpmFormat> format = formats.find(controller.getDrive(row));
        if (format.isEmpty()) {
            dialogs.showError("Drive " + controller.getDrive(row).getLetter()
                    + " has no known CP/M format; select one in \"CP/M format\"", TITLE_CREATE);
            return;
        }
        dialogs.saveFile(TITLE_CREATE + " (" + format.get().id + ")", getDirectory(row), IMAGE_TYPES).ifPresent(image -> {
            try {
                DriveIO.format(image, format.get());
            } catch (IOException | IllegalArgumentException e) {
                dialogs.showError("Cannot create " + image + ": " + ErrorText.of(e), TITLE_CREATE);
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
            dialogs.showError("Cannot mount " + image + ": " + ErrorText.of(e), TITLE_MOUNT);
        }
        selectDrive(row);
    }

    private Path getDirectory(int row) {
        return controller.getDrive(row).getImage().map(Path::toAbsolutePath).map(Path::getParent).orElse(null);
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

    private static String formatPosition(int position) {
        return (position < 0) ? "-" : String.valueOf(position);
    }

    private static boolean isActive(int status, int bit) {
        return ((status >>> bit) & 1) == 0;
    }
}
