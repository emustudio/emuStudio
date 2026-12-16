/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DriveIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static java.util.stream.Collectors.joining;
import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

final class SettingsDialog extends DialogBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);
    private static final ImageIcon ICON_ON = GUI.loadIcon("/net/emustudio/plugins/device/mits88hdsk/icons/disk-mounted.png", SettingsDialog.class);
    private static final ImageIcon ICON_OFF = GUI.loadIcon("/net/emustudio/plugins/device/mits88hdsk/icons/disk-empty.png", SettingsDialog.class);
    private static final FileType DISK_IMAGES = new FileType("Disk images", "dsk", "bin", "img");
    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final GUI gui;
    private final Runnable onSave;
    private final boolean runningMits;
    private final DriveSettingsUI[] drives = new DriveSettingsUI[HdskController.DRIVE_COUNT];
    private final JToggleButton[] driveButtons = new JToggleButton[HdskController.DRIVE_COUNT];
    private final JComboBox<String> controllerType = new JComboBox<>(new String[]{"SIMH", "MITS"});
    private final JTextField image = new JTextField(32);
    private final JTextField sectorSize = new JTextField(8);
    private final JTextField sectorsPerTrack = new JTextField(8);
    private final JCheckBox readOnly = new JCheckBox("Read-only");
    private final JLabel selectedDrive = new JLabel();
    private final JLabel geometry = new JLabel();
    private final JLabel connection = new JLabel();
    private int currentDrive;
    private boolean displayedMits;

    SettingsDialog(JFrame parent, PluginSettings settings, boolean runningMits,
                   HdskController controller, MhdskController mitsController,
                   Dialogs dialogs, GUI gui, Runnable onSave) {
        super(parent, "88-HDSK Settings", false);
        this.settings = settings;
        this.dialogs = dialogs;
        this.gui = gui;
        this.onSave = onSave;
        this.runningMits = runningMits;
        controllerType.setSelectedItem(settings.getString("controllerType").orElse("SIMH"));
        displayedMits = isMits();
        for (int i = 0; i < drives.length; i++) {
            DriveSettingsUI drive = new DriveSettingsUI();
            drive.image = settings.getString("image" + i).orElse("");
            drive.sectorSize = String.valueOf(settings.getInt("sectorSize" + i).orElse(HardDisk.DEFAULT_SECTOR_SIZE));
            drive.sectorsPerTrack = String.valueOf(settings.getInt("sectorsPerTrack" + i).orElse(HardDisk.DEFAULT_SECTORS_PER_TRACK));
            drive.readOnly = settings.getBoolean("readOnly" + i).orElse(false);
            if (displayedMits == runningMits) {
                if (controller != null) {
                    drive.image = controller.imagePath(i).map(Path::toString).orElse("");
                    if (!drive.image.isBlank()) drive.readOnly = controller.isReadOnly(i);
                    drive.sectorSize = String.valueOf(controller.sectorSize(i));
                    drive.sectorsPerTrack = String.valueOf(controller.sectorsPerTrack(i));
                } else if (mitsController != null && i < MhdskController.PLATTER_COUNT) {
                    Path path = mitsController.getImage(i);
                    drive.image = path == null ? "" : path.toString();
                    if (path != null) {
                        drive.readOnly = mitsController.isReadOnly(i);
                    }
                }
            }
            drives[i] = drive;
            driveButtons[i] = new JToggleButton();
        }
        buildContent();
    }

    private boolean isMits() {
        return "MITS".equals(controllerType.getSelectedItem());
    }

    @Override
    protected JComponent initializeComponents() {
        ButtonGroup group = new ButtonGroup();
        JPanel selection = gui.panel("insets dialog", "[][grow]", "[][][]");
        selection.add(gui.label("Drive:"));
        JPanel buttons = gui.panel("insets 0, wrap 8", "[][][][][][][][]", "[][]");
        for (int i = 0; i < driveButtons.length; i++) {
            int index = i;
            JToggleButton button = driveButtons[i];
            group.add(button);
            button.setFont(FONT_MONOSPACED.deriveFont(14.0f));
            button.setFocusPainted(false);
            button.addActionListener(e -> {
                storeDrive();
                currentDrive = index;
                loadDrive();
            });
            buttons.add(button, "hidemode 3");
        }
        selection.add(buttons, "growx, wrap");
        selection.add(selectedDrive, "skip 1, wrap");
        image.getDocument().addDocumentListener(new DocumentListener() {
            private void updateIcon() {
                driveButtons[currentDrive].setIcon(image.getText().isBlank() ? ICON_OFF : ICON_ON);
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                updateIcon();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateIcon();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateIcon();
            }
        });

        JButton browse = gui.button("Browse...");
        browse.addActionListener(e -> browse());
        JButton create = gui.button("Create image");
        create.setToolTipText("Create a new image; Save mounts it on the selected drive.");
        create.addActionListener(e -> createImage());
        JButton createCpm = gui.button("Create CP/M image");
        createCpm.setToolTipText("Create a formatted CP/M image; Save mounts it on the selected drive.");
        createCpm.addActionListener(e -> createCpmImage(createCpm));
        JButton unmount = gui.button("Unmount");
        unmount.setToolTipText("Remove this image when saving settings.");
        unmount.addActionListener(e -> image.setText(""));
        JButton unmountAll = gui.button("Unmount all");
        unmountAll.setToolTipText("Remove all images for this controller when saving settings.");
        unmountAll.addActionListener(e -> {
            for (int i = 0; i < driveCount(); i++) {
                drives[i].image = "";
                driveButtons[i].setIcon(ICON_OFF);
            }
            image.setText("");
        });
        JPanel media = gui.panel("insets dialog", "[][grow]", "[][][]");
        media.add(gui.label("Image:"));
        media.add(image, "growx, wrap");
        media.add(browse, "skip 1, split 5");
        media.add(create);
        media.add(createCpm);
        media.add(unmount);
        media.add(unmountAll, "push, align right, wrap");
        media.add(readOnly, "skip 1");

        JButton defaults = gui.button("Set default");
        defaults.addActionListener(e -> {
            sectorSize.setText(String.valueOf(HardDisk.DEFAULT_SECTOR_SIZE));
            sectorsPerTrack.setText(String.valueOf(HardDisk.DEFAULT_SECTORS_PER_TRACK));
        });
        JPanel parameters = gui.section("Parameters", "insets dialog", "[][grow][][]", "[][][]");
        parameters.add(gui.label("Sectors per track:"));
        parameters.add(sectorsPerTrack, "growx, wrap");
        parameters.add(gui.label("Sector size:"));
        parameters.add(sectorSize, "growx");
        parameters.add(gui.label("bytes"));
        parameters.add(defaults, "wrap");
        parameters.add(geometry, "span");

        JTabbedPane tabs = createSettingsTabs(selection, media, parameters, defaults);
        JButton save = gui.button("Save");
        save.addActionListener(e -> saveSettings());
        rootPane.setDefaultButton(save);
        gui.buttonMakePrimary(save);
        JPanel content = gui.panel("insets 0, fill", "[grow]", "[grow][]");
        content.add(tabs, "grow, wrap");
        content.add(save, "align right, gapright 6, gapbottom 6");
        updateMode();
        defaults.setEnabled(!displayedMits);
        return content;
    }

    private JTabbedPane createSettingsTabs(JPanel selection, JPanel media, JPanel parameters, JButton defaults) {
        JPanel drive = gui.panel("insets dialog", "[grow]", "[][][]");
        drive.add(selection, "growx, wrap");
        drive.add(media, "growx, wrap");
        drive.add(parameters, "growx");

        JPanel interfacePanel = gui.panel("insets dialog", "[][grow]", "[][][]");
        interfacePanel.add(gui.label("Controller:"));
        interfacePanel.add(controllerType, "wrap");
        interfacePanel.add(connection, "span, wrap");
        interfacePanel.add(gui.label("<html>Controller changes take effect after reopening the computer.<br>"
                + "Update schema connections to match the selected controller.</html>"), "span");
        controllerType.addActionListener(e -> {
            storeDrive();
            displayedMits = isMits();
            if (currentDrive >= driveCount()) {
                currentDrive = 0;
            }
            updateMode();
            defaults.setEnabled(!displayedMits);
            pack();
        });

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Drive settings", drive);
        tabs.addTab("Controller", interfacePanel);
        return tabs;
    }

    private int driveCount() {
        return displayedMits ? MhdskController.PLATTER_COUNT : HdskController.DRIVE_COUNT;
    }

    private void updateMode() {
        for (int i = 0; i < driveButtons.length; i++) {
            driveButtons[i].setIcon(drives[i].image.isBlank() ? ICON_OFF : ICON_ON);
            driveButtons[i].setVisible(i < driveCount());
            driveButtons[i].setText(displayedMits ? (i / 2) + ((i & 1) == 0 ? "R" : "F")
                    : String.valueOf((char) ('A' + i)));
        }
        sectorSize.setEnabled(!displayedMits);
        sectorsPerTrack.setEnabled(!displayedMits);
        geometry.setText(displayedMits ? Platter.CYLINDERS + " cylinders, 2 surfaces per platter. Fixed geometry."
                : "Sector sizes (bytes): " + HardDisk.SECTOR_SIZES.stream().map(String::valueOf).collect(joining(", "))
                + ". Sectors per track: " + HardDisk.MIN_SECTORS_PER_TRACK + "–" + HardDisk.MAX_SECTORS_PER_TRACK + ".");
        connection.setText(displayedMits
                ? "<html>MITS 88-HDSK / MHDSK: connect to 88-PIO in 88-4PIO mode.<br>"
                + "At least two PIAs; bundled configuration uses A0h–A7h.</html>"
                : "<html>SIMH HDSK: connect to CPU port FDh and byte memory for DMA.</html>");
        loadDrive();
    }

    private void storeDrive() {
        DriveSettingsUI drive = drives[currentDrive];
        drive.image = image.getText().trim();
        if (!displayedMits) {
            drive.sectorSize = sectorSize.getText().trim();
            drive.sectorsPerTrack = sectorsPerTrack.getText().trim();
        }
        drive.readOnly = readOnly.isSelected();
    }

    private void loadDrive() {
        DriveSettingsUI drive = drives[currentDrive];
        driveButtons[currentDrive].setSelected(true);
        selectedDrive.setText(displayedMits ? "Unit " + (currentDrive / 2)
                + ((currentDrive & 1) == 0 ? " removable platter" : " fixed platter")
                : "Drive " + (char) ('A' + currentDrive) + " (" + currentDrive + ")");
        image.setText(drive.image);
        sectorSize.setText(displayedMits ? String.valueOf(Platter.SECTOR_SIZE) : drive.sectorSize);
        sectorsPerTrack.setText(displayedMits ? String.valueOf(Platter.SECTORS) : drive.sectorsPerTrack);
        readOnly.setSelected(drive.readOnly);
    }

    private void browse() {
        try {
            Path directory = image.getText().isBlank() ? Path.of(System.getProperty("user.dir"))
                    : Path.of(image.getText().trim()).toAbsolutePath().getParent();
            dialogs.chooseFile("Open disk image", "Open", directory, false, List.of(DISK_IMAGES))
                    .ifPresent(path -> image.setText(path.toString()));
        } catch (IllegalArgumentException e) {
            dialogs.showError("Invalid image path.", "Open disk image");
            image.requestFocusInWindow();
        }
    }

    private void createImage() {
        try {
            Path directory = image.getText().isBlank() ? Path.of(System.getProperty("user.dir"))
                    : Path.of(image.getText().trim()).toAbsolutePath().getParent();
            dialogs.chooseFile("Create disk image", "Create", directory, true, List.of(DISK_IMAGES))
                    .ifPresent(path -> {
                        try {
                            if (isMits()) {
                                MhdskController.createImage(path);
                            } else {
                                Files.createFile(path);
                            }
                            image.setText(path.toString());
                        } catch (IOException | IllegalArgumentException e) {
                            dialogs.showError("Could not create image: " + e.getMessage(), "Create disk image");
                        }
                    });
        } catch (IllegalArgumentException e) {
            dialogs.showError("Invalid image path.", "Create disk image");
            image.requestFocusInWindow();
        }
    }

    private void createCpmImage(JButton button) {
        CpmFormat format = isMits() ? HdskCpmFormat.MITS : HdskCpmFormat.SIMH;
        try {
            if (!isMits() && !HdskCpmFormat.supportsSimhGeometry(
                    Numbers.parseRadix(sectorSize.getText().trim()), Numbers.parseRadix(sectorsPerTrack.getText().trim()))) {
                throw new IllegalArgumentException("SIMH CP/M 2.2 uses 32 sectors per track and 128-byte sectors");
            }
            int drive = currentDrive;
            boolean mits = displayedMits;
            Path directory = image.getText().isBlank() ? Path.of(System.getProperty("user.dir"))
                    : Path.of(image.getText().trim()).toAbsolutePath().getParent();
            dialogs.chooseFile("Create CP/M image", "Create", directory, true, List.of(DISK_IMAGES))
                    .ifPresent(path -> {
                        button.setEnabled(false);
                        CompletableFuture.runAsync(() -> {
                            try {
                                DriveIO.format(path, format);
                            } catch (IOException failure) {
                                throw new UncheckedIOException(failure);
                            }
                        }).whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
                            button.setEnabled(true);
                            if (failure != null) {
                                dialogs.showError(HdskCpmFiles.errorMessage(failure), "Create CP/M image");
                            } else if (isDisplayable() && currentDrive == drive && displayedMits == mits) {
                                image.setText(path.toString());
                            } else {
                                dialogs.showInfo("Created " + path, "Create CP/M image");
                            }
                        }));
                    });
        } catch (IllegalArgumentException failure) {
            dialogs.showError(failure.getMessage(), "Create CP/M image");
        }
    }

    private void saveSettings() {
        storeDrive();
        int[] sizes = new int[driveCount()];
        int[] sectors = new int[driveCount()];
        for (int i = 0; i < driveCount(); i++) {
            try {
                DriveSettingsUI drive = drives[i];
                if (!displayedMits) {
                    sizes[i] = Numbers.parseRadix(drive.sectorSize);
                    sectors[i] = Numbers.parseRadix(drive.sectorsPerTrack);
                    HardDisk.validateGeometry(sizes[i], sectors[i]);
                }
                if (!drive.image.isBlank()) {
                    Path path = Path.of(drive.image);
                    if (displayedMits) {
                        if (!Files.isRegularFile(path) || Files.size(path) != Platter.CAPACITY) {
                            throw new IOException("MHDSK platter must contain exactly " + Platter.CAPACITY + " bytes");
                        }
                    } else if (!Files.isRegularFile(path)) {
                        throw new IOException("Choose an existing disk image or use Create image.");
                    }
                    if (!Files.isReadable(path) || (!drive.readOnly && !Files.isWritable(path))) {
                        throw new IOException("Disk image is not accessible with the selected write protection");
                    }
                }
            } catch (IOException | IllegalArgumentException e) {
                currentDrive = i;
                loadDrive();
                dialogs.showError(selectedDrive.getText() + ": " + e.getMessage(), "Save settings");
                return;
            }
        }
        try {
            for (int i = 0; i < driveCount(); i++) {
                DriveSettingsUI drive = drives[i];
                settings.set("image" + i, drive.image.isBlank() ? null : drive.image);
                settings.set("readOnly" + i, drive.readOnly ? true : null);
                if (!displayedMits) {
                    settings.set("sectorSize" + i, sizes[i]);
                    settings.set("sectorsPerTrack" + i, sectors[i]);
                }
            }
            settings.set("controllerType", displayedMits ? "MITS" : "SIMH");
            onSave.run();
            if (displayedMits != runningMits) {
                dialogs.showInfo("Reopen the computer to use the selected controller. "
                        + "Update its schema connections as shown on the Controller tab.", "88-HDSK Settings");
            }
            dispose();
        } catch (RuntimeException e) {
            LOGGER.error("Could not save HDSK settings", e);
            dialogs.showError("Could not save or apply settings: " + e.getMessage(), "Save settings");
        }
    }

    private static final class DriveSettingsUI {
        String image;
        String sectorSize;
        String sectorsPerTrack;
        boolean readOnly;
    }
}
