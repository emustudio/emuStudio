/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class SettingsDialogTest extends AbstractSwingTest {
    private static final String CREATE_IMAGE = "Create CP/M Image";
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private final Dialogs dialogs = createStrictMock(Dialogs.class);
    private final GUI gui = createNiceMock(GUI.class);
    private final DiskSettings settings = new DiskSettings(PluginSettings.UNAVAILABLE);
    private final DriveCollection drives = new DriveCollection(createNiceMock(Context8080.class), settings, dialogs);
    private SettingsDialog window;

    @Before
    public void setUp() {
        expect(gui.panel(anyString(), anyString(), anyString())).andAnswer(JPanel::new).anyTimes();
        expect(gui.section(anyString(), anyString(), anyString(), anyString())).andAnswer(JPanel::new).anyTimes();
        expect(gui.button(anyString())).andAnswer(() -> new JButton((String) getCurrentArgument(0))).anyTimes();
        expect(gui.label(anyString())).andAnswer(() -> new JLabel((String) getCurrentArgument(0))).anyTimes();
        expect(gui.scrollPane(anyObject())).andAnswer(() -> new JScrollPane(getCurrentArgument(0))).anyTimes();
        replay(gui);
        settings.addObserver(drives::reset);
    }

    @After
    public void tearDown() {
        drives.destroy();
    }

    @Test
    public void creationOnAnEmptyDriveFillsTheFieldAndWaitsForMount() {
        Path image = temporary.getRoot().toPath().resolve("empty.dsk");
        expectDestination(image);
        replay(dialogs);

        openSettings();
        clickToggle("B");
        createImage();
        assertTrue(Files.isRegularFile(image));
        assertEquals(image.toString(), onEdt(() -> imageField().getText()));
        assertFalse(drives.get(1).isMounted());

        triggerButton(findButton(window, "Save"));
        assertFalse(drives.get(1).isMounted());
        openSettings();
        clickToggle("B");
        assertEquals(image.toString(), onEdt(() -> imageField().getText()));
        clickToggle("Mount");
        assertEquals(image, drives.get(1).getDriveParameters().mountedFloppy);
        verify(dialogs);
    }

    @Test
    public void creationOnAnOccupiedDrivePreservesTheMountedImage() throws Exception {
        Path mounted = temporary.newFile("mounted.dsk").toPath();
        drives.get(1).mount(mounted);
        Path image = temporary.getRoot().toPath().resolve("new.dsk");
        expectDestination(image);
        dialogs.showInfo("Created " + image, CREATE_IMAGE);
        replay(dialogs);

        openSettings();
        clickToggle("B");
        createImage();
        assertTrue(Files.isRegularFile(image));
        assertEquals(mounted.toString(), onEdt(() -> imageField().getText()));
        clickToggle("A");
        assertEquals(mounted, drives.get(1).getDriveParameters().mountedFloppy);
        verify(dialogs);
    }

    @Test
    public void creationReportsAnExistingDestinationAndPreservesIt() throws Exception {
        Path image = temporary.newFile("existing.dsk").toPath();
        Files.writeString(image, "existing contents");
        expectDestination(image);
        dialogs.showError("A file already exists at " + image, CREATE_IMAGE);
        replay(dialogs);

        openSettings();
        createImage();
        assertEquals("existing contents", Files.readString(image));
        assertFalse(drives.get(0).isMounted());
        verify(dialogs);
    }

    private void openSettings() {
        window = onEdt(() -> new SettingsDialog(null, settings, drives, dialogs, gui,
                new CpmDiskFiles(drives, MachineControl.UNAVAILABLE)));
        showDialog(window);
    }

    private void expectDestination(Path image) {
        expect(dialogs.chooseFile(eq(CREATE_IMAGE), eq("Create"), anyObject(), eq(true), anyObject()))
                .andReturn(Optional.of(image));
    }

    private void createImage() {
        runOnEdt(() -> {
            SwingUtilities.invokeLater(() -> {
                Window picker = Arrays.stream(window.getOwnedWindows()).filter(Window::isShowing)
                        .findFirst().orElseThrow();
                try {
                    JOptionPane options = findComponent(picker, JOptionPane.class, pane -> true);
                    options.setInputValue("cpm3-simh");
                    options.setValue(JOptionPane.OK_OPTION);
                } finally {
                    picker.dispose();
                }
            });
            findButton(window, CREATE_IMAGE).doClick(0);
        });
    }

    private void clickToggle(String text) {
        triggerButton(findComponent(window, JToggleButton.class, button -> text.equals(button.getText())));
    }

    private JTextField imageField() {
        return findComponent(window, JTextField.class, field -> field.getText().endsWith(".dsk"));
    }
}
