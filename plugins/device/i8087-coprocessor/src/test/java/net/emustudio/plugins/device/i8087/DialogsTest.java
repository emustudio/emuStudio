/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class DialogsTest {
    private final GUI gui = niceMock(GUI.class);

    @Before
    public void prepareGui() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        expect(gui.panel(anyString(), anyString(), anyString())).andStubAnswer(JPanel::new);
        expect(gui.label(anyString())).andStubAnswer(() -> new JLabel((String) getCurrentArgument(0)));
        expect(gui.button(anyString())).andStubAnswer(() -> new JButton((String) getCurrentArgument(0)));
        expect(gui.buttonMakePrimary(anyObject(JButton.class))).andStubAnswer(() -> getCurrentArgument(0));
        expect(gui.scrollPane(anyObject(Component.class))).andStubAnswer(() -> new JScrollPane(getCurrentArgument(0)));
        replay(gui);
    }

    @Test
    public void installCheckboxLoadsTheSavedSettingAndSavePersistsIt() throws Exception {
        PluginSettings settings = mock(PluginSettings.class);
        expect(settings.getBoolean(DeviceImpl.ENABLED)).andReturn(Optional.of(false)).times(2);
        settings.set(DeviceImpl.ENABLED, true);
        replay(settings);

        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog cancelled = new SettingsDialog(null, gui, null, settings);
            try {
                checkbox(cancelled).setSelected(true);
                button(cancelled, "Cancel").doClick();
                assertFalse(cancelled.isDisplayable());
            } finally {
                cancelled.dispose();
            }
            SettingsDialog dialog = new SettingsDialog(null, gui, null, settings);
            try {
                JCheckBox install = checkbox(dialog);
                assertFalse(install.isSelected());
                install.setSelected(true);
                dialog.getRootPane().getDefaultButton().doClick();
                assertFalse(dialog.isDisplayable());
            } finally {
                dialog.dispose();
            }
        });
        verify(settings);
    }

    @Test
    public void failedSaveLeavesSettingsOpen() throws Exception {
        PluginSettings settings = mock(PluginSettings.class);
        Dialogs dialogs = mock(Dialogs.class);
        expect(settings.getBoolean(DeviceImpl.ENABLED)).andReturn(Optional.of(false));
        settings.set(DeviceImpl.ENABLED, true);
        expectLastCall().andThrow(new IllegalStateException("Cannot save settings"));
        dialogs.showError("Cannot save settings", "Intel 8087 settings");
        replay(settings, dialogs);

        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog dialog = new SettingsDialog(null, gui, dialogs, settings);
            try {
                checkbox(dialog).setSelected(true);
                dialog.getRootPane().getDefaultButton().doClick();
                assertTrue(dialog.isDisplayable());
            } finally {
                dialog.dispose();
            }
        });
        verify(settings, dialogs);
    }

    @Test
    public void statusRefreshShowsTheStackAndBusyFlag() throws Exception {
        NumericCoprocessor chip = new NumericCoprocessor(true);
        SwingUtilities.invokeAndWait(() -> {
            StatusDialog dialog = new StatusDialog(null, gui, chip);
            try {
                JTable stack = descendants(dialog).filter(JTable.class::isInstance)
                        .map(JTable.class::cast).findFirst().orElseThrow();
                assertEquals("Empty", stack.getValueAt(0, 2));
                chip.escape(0xd9, 0xe8, 0, -1, 0); // FLD1
                dialog.setVisible(true);
                assertTrue(hasLabel(dialog, "Busy"));
                chip.advance(100);
                dialog.setVisible(true);
                assertTrue(hasLabel(dialog, "Idle"));
                assertEquals("3FFF 8000000000000000", stack.getValueAt(0, 1));
                assertEquals("Valid", stack.getValueAt(0, 2));
                assertFalse(stack.isCellEditable(0, 1));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static boolean hasLabel(Container container, String text) {
        return descendants(container).filter(JLabel.class::isInstance)
                .map(JLabel.class::cast).anyMatch(label -> text.equals(label.getText()));
    }

    private static JCheckBox checkbox(Container container) {
        return descendants(container).filter(JCheckBox.class::isInstance)
                .map(JCheckBox.class::cast).findFirst().orElseThrow();
    }

    private static JButton button(Container container, String text) {
        return descendants(container).filter(JButton.class::isInstance)
                .map(JButton.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<Component> descendants(Container container) {
        return Arrays.stream(container.getComponents()).flatMap(component -> component instanceof Container
                ? Stream.concat(Stream.of(component), descendants((Container) component)) : Stream.of(component));
    }
}
