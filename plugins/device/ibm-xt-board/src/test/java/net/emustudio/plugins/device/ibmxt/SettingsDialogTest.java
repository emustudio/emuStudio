/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class SettingsDialogTest {
    private static final String TITLE = "IBM PC/XT motherboard settings";
    private static final String BIOS_LABEL = "BIOS ROM";
    private static final String KEYBOARD_LABEL = "Input file name:";

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    private final PluginSettings settings = mock(PluginSettings.class);
    private final Dialogs dialogs = mock(Dialogs.class);
    private final GUI gui = mock(GUI.class);
    private SettingsDialog dialog;

    @Before
    public void createGuiFixture() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        expect(gui.panel(anyString(), anyString(), anyString())).andStubAnswer(JPanel::new);
        expect(gui.section(eq("System"), anyString(), anyString(), anyString())).andStubAnswer(JPanel::new);
        expect(gui.section(eq("Redirect input"), anyString(), anyString(), anyString())).andStubAnswer(JPanel::new);
        expect(gui.label(anyString())).andStubAnswer(() -> new JLabel((String) getCurrentArgument(0)));
        expect(gui.textField(anyString(), anyInt())).andStubAnswer(() ->
                new JTextField(getCurrentArgument(0), getCurrentArgument(1)));
        expect(gui.button(anyString())).andStubAnswer(() -> new JButton((String) getCurrentArgument(0)));
        expect(gui.buttonMakePrimary(anyObject(JButton.class))).andStubAnswer(() -> getCurrentArgument(0));
        replay(gui);
    }

    @After
    public void closeDialog() throws Exception {
        if (dialog != null) {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    @Test
    public void opensWithDefaultsAndCancelDiscardsEdits() throws Exception {
        openWithSettings(null, null, null, () -> {
            assertEquals("xt-bios.bin", field(BIOS_LABEL).getText());
            assertEquals("", field(KEYBOARD_LABEL).getText());
            assertEquals(2500, spinner().getValue());
            assertEquals("Save", dialog.getRootPane().getDefaultButton().getText());
            field(BIOS_LABEL).setText("other.rom");
            field(KEYBOARD_LABEL).setText("keys.txt");
            spinner().setValue(800);

            button("Cancel").doClick();

            assertFalse(dialog.isDisplayable());
        });
    }

    @Test
    public void savesTrimmedPathsAndCommitsTypedDelay() throws Exception {
        Path bios = createBios();
        Path keys = Files.writeString(files.newFile("keys.txt").toPath(), "TEST\\n");
        settings.set("firmwareFileName", bios.toString());
        settings.set(DeviceImpl.CONVENTIONAL_RAM_KIB, XtMemory.DEFAULT_RAM_KIB);
        settings.set("inputFileName", keys.toString());
        settings.set("keyboardDelayMillis", 350);

        openWithSettings("saved.rom", "saved.txt", 700, () -> {
            assertEquals("saved.rom", field(BIOS_LABEL).getText());
            assertEquals("saved.txt", field(KEYBOARD_LABEL).getText());
            assertEquals(700, spinner().getValue());
            field(BIOS_LABEL).setText(" " + bios + " ");
            field(KEYBOARD_LABEL).setText(" " + keys + " ");
            delayText().setText("350");

            save();

            assertFalse(dialog.isDisplayable());
        });
    }

    @Test
    public void acceptsAnEmptyKeyboardFileAndZeroDelay() throws Exception {
        Path bios = createBios();
        settings.set("firmwareFileName", bios.toString());
        settings.set(DeviceImpl.CONVENTIONAL_RAM_KIB, XtMemory.DEFAULT_RAM_KIB);
        settings.set("inputFileName", "");
        settings.set("keyboardDelayMillis", 0);

        openWithSettings(bios.toString(), "saved.txt", 2500, () -> {
            field(KEYBOARD_LABEL).setText("   ");
            delayText().setText("0");

            save();

            assertFalse(dialog.isDisplayable());
        });
    }

    @Test
    public void browseUpdatesOnlyItsFieldAndCancelPreservesTheSelection() throws Exception {
        Path bios = Path.of("selected.rom");
        Path keys = Path.of("selected.txt");
        String chooseBios = "Select a BIOS ROM";
        String chooseKeys = "Select input file";
        expect(dialogs.chooseFile(chooseBios, "Select", null, false,
                List.of(new FileType("ROM images", "bin", "rom")))).andReturn(Optional.of(bios));
        expect(dialogs.chooseFile(chooseKeys, "Select", null, false,
                List.of(new FileType("Text files", "txt"))))
                .andReturn(Optional.of(keys)).andReturn(Optional.empty());

        openWithSettings("saved.rom", "saved.txt", 700, () -> {
            button(chooseBios).doClick();
            assertEquals(bios.toString(), field(BIOS_LABEL).getText());
            assertEquals("saved.txt", field(KEYBOARD_LABEL).getText());
            button(chooseKeys).doClick();
            assertEquals(keys.toString(), field(KEYBOARD_LABEL).getText());
            button(chooseKeys).doClick();
            assertEquals(keys.toString(), field(KEYBOARD_LABEL).getText());
            assertEquals(bios.toString(), field(BIOS_LABEL).getText());
        });
    }

    @Test
    public void rejectsWrongSizedBiosWithoutSavingOrClosing() throws Exception {
        Path invalidBios = files.newFile("invalid.rom").toPath();
        dialogs.showError(invalidBios + " must be an 8, 16, 32, 40 or 64 KiB system ROM", TITLE);

        openWithSettings(invalidBios.toString(), "", 700, () -> {
            save();
            assertTrue(dialog.isDisplayable());
        });
    }

    @Test
    public void rejectsMissingKeyboardFileAndDirectoriesWithoutSavingOrClosing() throws Exception {
        Path bios = createBios();
        Path directory = files.newFolder("keys").toPath();
        dialogs.showError("Input file is missing", TITLE);
        expectLastCall().times(2);

        openWithSettings(bios.toString(), directory.resolve("missing.txt").toString(), 700, () -> {
            save();
            assertTrue(dialog.isDisplayable());
            field(KEYBOARD_LABEL).setText(directory.toString());
            save();
            assertTrue(dialog.isDisplayable());
        });
    }

    @Test
    public void rejectsMalformedInputWithoutSavingOrClosing() throws Exception {
        Path bios = createBios();
        Path keys = Files.writeString(files.newFile("keys.txt").toPath(), "a\\q");
        dialogs.showError(keys + " at character 2 - unknown escape \\q", TITLE);

        openWithSettings(bios.toString(), keys.toString(), 700, () -> {
            save();
            assertTrue(dialog.isDisplayable());
        });
    }

    @Test
    public void rejectsNegativeAndUnparseableDelayWithoutSavingOrClosing() throws Exception {
        Path bios = createBios();
        dialogs.showError("Enter a nonnegative input delay in milliseconds.", TITLE);
        expectLastCall().times(2);

        openWithSettings(bios.toString(), "", 700, () -> {
            delayText().setText("-1");
            save();
            assertTrue(dialog.isDisplayable());
            delayText().setText("invalid");
            save();
            assertTrue(dialog.isDisplayable());
        });
    }

    @Test
    public void reportsSettingsWriteFailureAndLeavesDialogOpen() throws Exception {
        Path bios = createBios();
        settings.set("firmwareFileName", bios.toString());
        expectLastCall().andThrow(new IllegalStateException("Settings are read-only"));
        dialogs.showError("Settings are read-only", TITLE);

        openWithSettings(bios.toString(), "", 700, () -> {
            save();
            assertTrue(dialog.isDisplayable());
        });
    }

    private void openWithSettings(String bios, String keyboard, Integer delay, Runnable check) throws Exception {
        expect(settings.getString("firmwareFileName")).andReturn(Optional.ofNullable(bios));
        expect(settings.getString("inputFileName")).andReturn(Optional.ofNullable(keyboard));
        expect(settings.getInt(DeviceImpl.CONVENTIONAL_RAM_KIB)).andReturn(Optional.empty());
        expect(settings.getInt("keyboardDelayMillis")).andReturn(Optional.ofNullable(delay));
        replay(settings, dialogs);
        SwingUtilities.invokeAndWait(() -> {
            dialog = new SettingsDialog(null, gui, dialogs, settings);
            check.run();
        });
        verify(settings, dialogs);
    }

    private Path createBios() throws IOException {
        return Files.write(files.newFile("valid.rom").toPath(), new byte[8192]);
    }

    private JTextField field(String label) {
        return (JTextField) label(label).getLabelFor();
    }

    private JSpinner spinner() {
        return (JSpinner) label("Input delay:").getLabelFor();
    }

    private JFormattedTextField delayText() {
        return ((JSpinner.DefaultEditor) spinner().getEditor()).getTextField();
    }

    private JLabel label(String text) {
        return components(dialog).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .filter(label -> text.equals(label.getText())).findFirst().orElseThrow();
    }

    private JButton button(String name) {
        return components(dialog).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(button -> name.equals(button.getAccessibleContext().getAccessibleName()))
                .findFirst().orElseThrow();
    }

    private Stream<Component> components(Component component) {
        if (component instanceof Container) {
            return Stream.concat(Stream.of(component),
                    Arrays.stream(((Container) component).getComponents()).flatMap(this::components));
        }
        return Stream.of(component);
    }

    private void save() {
        dialog.getRootPane().getDefaultButton().doClick();
    }
}
