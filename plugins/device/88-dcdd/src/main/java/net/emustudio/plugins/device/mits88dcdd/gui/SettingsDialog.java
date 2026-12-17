/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static net.emustudio.plugins.device.mits88dcdd.DiskSettings.*;
import static net.emustudio.plugins.device.mits88dcdd.gui.Constants.*;

public class SettingsDialog extends DialogBase {
    private final static Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);
    private static final String CREATE_IMAGE = "Create CP/M Image";
    private static final String UNSPECIFIED_FORMAT = "Unspecified";
    private final GUI gui;
    private final Dialogs dialogs;
    private final DiskSettings settings;
    private final DriveCollection drives;
    private final CpmFileBrowser fileBrowser;
    private final List<String> cpmFormatIds;

    private final List<DriveSettingsUI> driveSettingsUI = new ArrayList<>();
    private final List<JToggleButton> driveButtons = new ArrayList<>();
    private final JToggleButton btnMountUnmount = new JToggleButton("Mount");
    private final JCheckBox chkInterruptsSupported = new JCheckBox("Interrupts supported");
    private final JSpinner spnInterruptVector = new JSpinner(new SpinnerNumberModel(0, 0, 7, 1));
    private final JTextField txtImageFile = new JTextField();
    private final JComboBox<String> cpmFormat = new JComboBox<>();
    private final JCheckBox writeProtected = new JCheckBox("Write-protected");
    private final JTextField txtPort1 = new JTextField(String.format("0x%02X", DEFAULT_CPU_PORT1));
    private final JTextField txtPort2 = new JTextField(String.format("0x%02X", DEFAULT_CPU_PORT2));
    private final JTextField txtPort3 = new JTextField(String.format("0x%02X", DEFAULT_CPU_PORT3));
    private final JTextField txtSectorSize = new JTextField(String.valueOf(DiskSettings.DEFAULT_SECTOR_SIZE));
    private final JTextField txtSectorsPerTrack = new JTextField(String.valueOf(DiskSettings.DEFAULT_SECTORS_PER_TRACK));
    private int currentDriveIndex = 0;

    public SettingsDialog(JFrame parent, DiskSettings settings, DriveCollection drives, Dialogs dialogs, GUI gui,
                          CpmDiskFiles cpmFiles) {
        super(parent, "88-DCDD Settings", false);
        this.gui = gui;

        this.settings = Objects.requireNonNull(settings);
        this.drives = Objects.requireNonNull(drives);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.fileBrowser = new CpmFileBrowser(cpmFiles, gui);
        this.cpmFormatIds = readCpmFormats(cpmFiles);

        readSettings();

        for (char c = 'A'; c <= 'P'; c++) {
            driveButtons.add(new JToggleButton(String.valueOf(c)));
        }
        driveButtons.get(0).setSelected(true);
        updateGUI(0);
        buildContent();
    }

    private static boolean hasImage(String image) {
        return image != null && !image.isEmpty();
    }

    private static List<String> readCpmFormats(CpmDiskFiles files) {
        try {
            return files.formatIds();
        } catch (IllegalArgumentException ex) {
            LOGGER.error(ex.getMessage(), ex);
            return List.of();
        }
    }

    private void readSettings() {
        txtPort1.setText(String.format("0x%02X", settings.getPort1CPU()));
        txtPort2.setText(String.format("0x%02X", settings.getPort2CPU()));
        txtPort3.setText(String.format("0x%02X", settings.getPort3CPU()));
        spnInterruptVector.setValue(settings.getInterruptVector());
        chkInterruptsSupported.setSelected(settings.getInterruptsSupported());

        driveSettingsUI.clear();
        drives.foreach((i, drive) -> {
            driveSettingsUI.add(new DriveSettingsUI(settings.getDriveSettings(i), drive.getDriveParameters().mountedFloppy));
            return null;
        });
    }

    private void saveSettings() throws PluginInitializationException, RuntimeException {
        int parsedPort1 = parseInt(txtPort1, "Port1", txtPort1::getText);
        int parsedPort2 = parseInt(txtPort2, "Port2", txtPort2::getText);
        int parsedPort3 = parseInt(txtPort3, "Port3", txtPort3::getText);
        int interruptVector = ((Number) spnInterruptVector.getValue()).intValue();

        List<Integer> parsedSectorsPerTracks = new ArrayList<>();
        List<Integer> parsedSectorSizes = new ArrayList<>();

        drives.foreach((i, drive) -> {
            DriveSettingsUI dsui = driveSettingsUI.get(i);
            JToggleButton driveButton = driveButtons.get(i);
            parsedSectorsPerTracks.add(parseInt(driveButton, txtSectorsPerTrack, "Sectors per track", () -> dsui.sectorsPerTrack));
            parsedSectorSizes.add(parseInt(driveButton, txtSectorSize, "Sector size", () -> dsui.sectorSize));
            return null;
        });

        settings.setPort1CPU(parsedPort1);
        settings.setPort2CPU(parsedPort2);
        settings.setPort3CPU(parsedPort3);
        settings.setInterruptVector(interruptVector);
        settings.setInterruptsSupported(chkInterruptsSupported.isSelected());

        drives.foreach((i, drive) -> {
            DriveSettingsUI dsui = driveSettingsUI.get(i);
            DiskSettings.DriveSettings driveSettings = new DiskSettings.DriveSettings(
                    parsedSectorSizes.get(i), parsedSectorsPerTracks.get(i),
                    hasImage(dsui.image) ? dsui.image : null, dsui.mounted, dsui.readOnly);
            settings.setDriveSettings(i, driveSettings);
            return null;
        });
    }

    private void updateGUI(int index) {
        this.currentDriveIndex = index;
        DriveSettingsUI dsui = driveSettingsUI.get(index);
        txtSectorSize.setText(dsui.sectorSize);
        txtSectorsPerTrack.setText(dsui.sectorsPerTrack);

        boolean imagePresent = hasImage(dsui.image);
        boolean mounted = imagePresent && dsui.mounted;
        txtImageFile.setText(imagePresent ? Path.of(dsui.image).toAbsolutePath().toString() : "");
        btnMountUnmount.setSelected(mounted);
        btnMountUnmount.setText(mounted ? "Unmount" : "Mount");
        driveButtons.get(index).setIcon(imagePresent ? ICON_ON : ICON_OFF);
        var image = drives.get(index).getMountedImage();
        writeProtected.setSelected(image == null ? dsui.readOnly : image.readOnly);
        writeProtected.setEnabled(image == null);
        updateCpmFormat();
        fileBrowser.selectDrive(index);
    }

    private Optional<Path> selectedImagePath() {
        String input = txtImageFile.getText();
        if (input.isBlank()) return Optional.empty();
        try {
            return Optional.of(Path.of(input));
        } catch (InvalidPathException invalid) {
            return Optional.empty();
        }
    }

    private void updateCpmFormat() {
        Optional<Path> path = selectedImagePath();
        String selected = path.map(settings::getCpmFormat).orElse(UNSPECIFIED_FORMAT);
        List<String> choices = new ArrayList<>();
        choices.add(UNSPECIFIED_FORMAT);
        choices.addAll(cpmFormatIds);
        if (!choices.contains(selected)) choices.add(selected);
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>(choices.toArray(new String[0]));
        model.setSelectedItem(selected);
        cpmFormat.setModel(model);
        cpmFormat.setEnabled(path.isPresent());
    }

    private void selectCpmFormat() {
        selectedImagePath().ifPresent(path -> {
            String selected = (String) cpmFormat.getSelectedItem();
            drives.setCpmFormat(path, UNSPECIFIED_FORMAT.equals(selected) ? null : selected);
            fileBrowser.selectDrive(currentDriveIndex);
        });
    }

    private int parseInt(JComponent component, String name, Supplier<String> text) {
        try {
            return Numbers.parseRadix(text.get());
        } catch (NumberFormatException e) {
            dialogs.showError(name + ": Invalid number format", "Save settings");
            component.grabFocus();
            throw e;
        } catch (IllegalArgumentException e) {
            dialogs.showError(name + " must be greater than 0", "Save settings");
            component.grabFocus();
            throw e;
        }
    }

    private int parseInt(JToggleButton driveButton, JComponent component, String name, Supplier<String> text) {
        try {
            return parseInt(component, name, text);
        } catch (RuntimeException e) {
            driveButton.setSelected(true);
            throw e;
        }
    }

    private void createImage() {
        int sectorSize;
        int sectorsPerTrack;
        try {
            sectorSize = Numbers.parseRadix(txtSectorSize.getText());
            sectorsPerTrack = Numbers.parseRadix(txtSectorsPerTrack.getText());
        } catch (IllegalArgumentException ex) {
            dialogs.showError("Enter a valid sector size and sectors per track.", CREATE_IMAGE);
            return;
        }

        List<CpmFormat> formats;
        try {
            formats = CpmFormatCatalog.loadForDrive(sectorSize, sectorsPerTrack);
        } catch (IllegalArgumentException ex) {
            LOGGER.error(ex.getMessage(), ex);
            dialogs.showError(ex.getMessage(), CREATE_IMAGE);
            return;
        }
        if (formats.isEmpty()) {
            dialogs.showError("No bundled CP/M format matches this drive's geometry.", CREATE_IMAGE);
            return;
        }

        String[] formatIds = formats.stream().map(format -> format.id).toArray(String[]::new);
        Object selected = JOptionPane.showInputDialog(this, "CP/M disk format:", CREATE_IMAGE,
                JOptionPane.PLAIN_MESSAGE, null, formatIds, formatIds[0]);
        if (selected == null) {
            return;
        }
        CpmFormat format = formats.stream().filter(f -> f.id.equals(selected)).findFirst().orElseThrow();
        dialogs.chooseFile(CREATE_IMAGE, "Create", imageDirectory(), true, List.of())
                .ifPresent(path -> createImage(path, format));
    }

    private Path imageDirectory() {
        return Optional.ofNullable(driveSettingsUI.get(currentDriveIndex).image)
                .filter(SettingsDialog::hasImage)
                .map(image -> Path.of(image).toAbsolutePath().getParent())
                .orElseGet(() -> Path.of(System.getProperty("user.dir")));
    }

    private void createImage(Path path, CpmFormat format) {
        try {
            DriveIO.format(path, format);
            drives.setCpmFormat(path, format.id);
            if (drives.get(currentDriveIndex).isMounted()) {
                dialogs.showInfo("Created " + path, CREATE_IMAGE);
            } else {
                txtImageFile.setText(path.toAbsolutePath().toString());
                updateGUI(currentDriveIndex);
            }
        } catch (FileAlreadyExistsException ex) {
            dialogs.showError("A file already exists at " + path, CREATE_IMAGE);
        } catch (IOException ex) {
            LOGGER.error("88-DCDD: Could not create image: {}", path, ex);
            dialogs.showError("Could not create image: " + ex.getMessage(), CREATE_IMAGE);
        }
    }

    @Override
    protected JComponent initializeComponents() {
        JButton btnBrowse = gui.button("Browse...");
        JButton btnCreateImage = gui.button(CREATE_IMAGE);
        JButton btnUnmountAll = gui.button("Unmount all");
        JButton btnDriveDefault = gui.button("Set default");
        JButton btnCpuDefault = gui.button("Set default");
        JButton btnSave = gui.button("Save");

        ButtonGroup buttonGroup = new ButtonGroup();
        for (int i = 0; i < driveButtons.size(); i++) {
            setupDriveButton(buttonGroup, driveButtons.get(i), i);
        }

        // Drive selection: 2 rows of 8 buttons
        JPanel panelDriveSelection = gui.panel("insets dialog", "[][][][][][][][][]", "[][]");
        panelDriveSelection.add(gui.label("Drive:"), "span 1 2");
        for (int i = 0; i < 8; i++) {
            panelDriveSelection.add(driveButtons.get(i), i == 7 ? "wrap" : "");
        }
        for (int i = 8; i < 16; i++) {
            panelDriveSelection.add(driveButtons.get(i));
        }

        // Image file
        JPanel panelImage = gui.panel("insets dialog", "[][grow]", "[][][]");
        panelImage.add(gui.label("Image:"));
        panelImage.add(txtImageFile, "growx, wrap");
        panelImage.add(btnBrowse, "skip 1, split 4");
        panelImage.add(btnCreateImage);
        panelImage.add(btnMountUnmount);
        panelImage.add(btnUnmountAll, "push, align right, wrap");
        JLabel formatLabel = gui.label("CP/M format:");
        formatLabel.setLabelFor(cpmFormat);
        panelImage.add(formatLabel);
        panelImage.add(cpmFormat, "split 2");
        panelImage.add(writeProtected);

        // Parameters section
        JPanel panelParameters = gui.section("Parameters", "insets dialog", "[][grow][][]", "[][]");
        panelParameters.add(gui.label("Sectors per track:"));
        panelParameters.add(txtSectorsPerTrack, "growx, wrap");
        panelParameters.add(gui.label("Sector size:"));
        panelParameters.add(txtSectorSize, "growx");
        panelParameters.add(gui.label("bytes"));
        panelParameters.add(btnDriveDefault);

        JPanel panelDrive = gui.panel("insets dialog", "[grow]", "[][][][grow]");
        panelDrive.add(panelDriveSelection, "growx, wrap");
        panelDrive.add(panelImage, "growx, wrap");
        panelDrive.add(panelParameters, "growx, wrap");
        panelDrive.add(fileBrowser.getPanel(), "grow");

        JPanel panelCpu = gui.panel("insets dialog", "[][fill][][]", "[][][][]20[][][]");
        panelCpu.add(gui.label("Set CPU ports and interrupt vector used by this device."), "span, wrap");

        panelCpu.add(gui.label("Port 1:"));
        panelCpu.add(txtPort1);
        panelCpu.add(gui.label("(IN: Get flags"));
        panelCpu.add(gui.label("OUT: Select/unselect drive)"), "wrap");

        panelCpu.add(gui.label("Port 2:"));
        panelCpu.add(txtPort2);
        panelCpu.add(gui.label("(IN: Current sector"));
        panelCpu.add(gui.label("OUT: Set flags)"), "wrap");

        panelCpu.add(gui.label("Port 3:"));
        panelCpu.add(txtPort3);
        panelCpu.add(gui.label("(IN: Read data"));
        panelCpu.add(gui.label("OUT: Write data)"), "wrap");

        panelCpu.add(chkInterruptsSupported, "span, wrap");

        panelCpu.add(gui.label("Interrupt vector:"));
        panelCpu.add(spnInterruptVector);
        panelCpu.add(gui.label("(range 0-7)"), "wrap");

        panelCpu.add(btnCpuDefault, "span, align right");

        JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.addTab("Drive settings", panelDrive);
        tabbedPane.addTab("Connection with CPU", panelCpu);

        btnMountUnmount.addActionListener(e -> {
            DriveSettingsUI dsui = driveSettingsUI.get(currentDriveIndex);
            if (btnMountUnmount.isSelected()) {
                try {
                    Path path = selectedImagePath().orElseThrow(() -> new IOException("Choose a disk image"));
                    drives.mount(currentDriveIndex, path, dsui.readOnly);
                    dsui.image = txtImageFile.getText();
                    dsui.mounted = true;
                } catch (IOException ex) {
                    LOGGER.error("88-DCDD: Could not mount image: {}", txtImageFile.getText(), ex);
                    dialogs.showError("Could not mount image: " + ex.getMessage(), "Mount image");
                    txtImageFile.grabFocus();
                }
            } else {
                unmount(currentDriveIndex);
                return;
            }
            updateGUI(currentDriveIndex);
        });

        btnUnmountAll.addActionListener(e -> drives.foreach((i, drive) -> {
            unmount(i);
            return null;
        }));

        btnBrowse.addActionListener(e -> dialogs.chooseFile(
                "Open disk image", "Open", imageDirectory(), false,
                List.of(new FileType("Disk images", "dsk", "bin"))
        ).ifPresent(path -> txtImageFile.setText(path.toString())));
        btnCreateImage.addActionListener(e -> createImage());

        rootPane.setDefaultButton(btnSave);
        gui.buttonMakePrimary(btnSave);
        btnSave.addActionListener(e -> {
            try {
                saveSettings();
                dispose();
            } catch (PluginInitializationException ex) {
                LOGGER.error(DIALOG_TITLE + ": Could not re-attach CPU ports", ex);
                dialogs.showError("Could not re-attach CPU ports. Please see log for more details.", DIALOG_TITLE);
            } catch (RuntimeException ignored) {
                // already handled
            }
        });

        btnDriveDefault.addActionListener(e -> {
            txtSectorsPerTrack.setText(String.valueOf(DiskSettings.DEFAULT_SECTORS_PER_TRACK));
            txtSectorSize.setText(String.valueOf(DiskSettings.DEFAULT_SECTOR_SIZE));
        });

        btnCpuDefault.addActionListener(e -> {
            txtPort1.setText(String.format("0x%02X", DEFAULT_CPU_PORT1));
            txtPort2.setText(String.format("0x%02X", DEFAULT_CPU_PORT2));
            txtPort3.setText(String.format("0x%02X", DEFAULT_CPU_PORT3));
        });

        cpmFormat.addActionListener(event -> selectCpmFormat());
        writeProtected.addActionListener(event -> driveSettingsUI.get(currentDriveIndex).readOnly = writeProtected.isSelected());
        setupTextField(txtImageFile, (dsui, value) -> {
            dsui.image = value;
            updateCpmFormat();
        });
        setupTextField(txtSectorsPerTrack, (dsui, value) -> dsui.sectorsPerTrack = value);
        setupTextField(txtSectorSize, (dsui, value) -> dsui.sectorSize = value);

        // Main content: tabbed pane + save button
        JPanel content = gui.panel("insets 0, fill", "[grow]", "[grow][]");
        content.add(tabbedPane, "grow, wrap");
        content.add(btnSave, "align right, gapright 6, gapbottom 6");
        return content;
    }

    private void unmount(int index) {
        DriveSettingsUI drive = driveSettingsUI.get(index);
        drive.image = null;
        drive.mounted = false;
        drives.get(index).umount();
        updateGUI(index);
    }

    private void setupDriveButton(ButtonGroup group, JToggleButton button, int index) {
        group.add(button);
        button.setFont(DRIVE_BUTTON_FONT);
        button.setIcon(hasImage(driveSettingsUI.get(index).image) ? ICON_ON : ICON_OFF);
        button.setFocusPainted(false);
        button.addActionListener(e -> updateGUI(index));
    }

    private void setupTextField(JTextField textField, BiConsumer<DriveSettingsUI, String> property) {
        Consumer<DocumentEvent> handler = e -> property.accept(driveSettingsUI.get(currentDriveIndex), textField.getText());
        textField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                handler.accept(e);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                handler.accept(e);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                handler.accept(e);
            }
        });
    }

    private static class DriveSettingsUI {
        String sectorsPerTrack;
        String sectorSize;
        String image;
        boolean mounted;
        boolean readOnly;

        DriveSettingsUI(DiskSettings.DriveSettings driveSettings, Path mountedImage) {
            sectorsPerTrack = String.valueOf(driveSettings.sectorsPerTrack);
            sectorSize = String.valueOf(driveSettings.sectorSize);
            mounted = mountedImage != null;
            readOnly = driveSettings.readOnly;
            image = mounted ? mountedImage.toString() : Objects.toString(driveSettings.imagePath, "");
        }
    }
}
