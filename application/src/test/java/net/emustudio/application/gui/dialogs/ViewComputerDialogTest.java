/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import static net.emustudio.application.TestCpu.mockCpu;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;

public class ViewComputerDialogTest extends AbstractSwingTest {
    private static final String CPU_DOCS = "https://example.org/cpu-guide";
    private static final String DEVICE_DOCS = "https://example.net/device-guide#setup";
    private static final String DEVICE_DESCRIPTION = "Device description\n\nhttps://example.net/background";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void displaysTheOwningDescriptorForEachPlugin() throws Exception {
        try (ComputerConfig computerConfig = createComputerConfig()) {
            DialogFixture fixture = createFixture(computerConfig);
            var cpu = fixture.computer.getCPU().orElseThrow();
            var device = fixture.computer.getDevices().get(0);
            when(fixture.computer.getPluginDescriptor(cpu)).thenReturn(Optional.of(
                    descriptor("cpu", "Descriptor CPU", "1.2.3", "CPU rights", CPU_DOCS)));
            when(fixture.computer.getPluginDescriptor(device)).thenReturn(Optional.of(
                    descriptor("device", "Descriptor device", "4.5.6", "Device rights", DEVICE_DOCS)));
            ViewComputerDialog dialog = createDialog(fixture.computer, fixture.appSettings);
            showDialog(dialog);

            findLabel(dialog, "Descriptor CPU");
            findLabel(dialog, "1.2.3");
            findLabel(dialog, "CPU rights");
            triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));
            findLabel(dialog, "Descriptor device");
            findLabel(dialog, "4.5.6");
            findLabel(dialog, "Device rights");
            JTextArea description = findComponent(dialog, JTextArea.class, area -> true);
            assertEquals("Descriptor device purpose", onEdt(description::getText));
            JButton documentation = findButton(dialog, "User documentation");
            assertEquals(DEVICE_DOCS, onEdt(documentation::getToolTipText));
        }
    }

    @Test
    public void abstractSchemaShowsLoadedPluginTitles() throws Exception {
        Path installation = Path.of(System.getProperty("emustudio.test.installation"));
        AppSettings appSettings = new AppSettings(Config.inMemory(), false);
        Dialogs dialogs = mock(Dialogs.class);
        EmuStudioGui gui = new EmuStudioGui();
        try (ComputerConfig config = createComputerConfig()) {
            config.setCPU(pluginConfig("cpu", PLUGIN_TYPE.CPU, installation.resolve("cpu/8080-cpu.jar").toString(), 80, 60));
            config.setDevices(List.of(pluginConfig("speaker", PLUGIN_TYPE.DEVICE,
                    installation.resolve("device/pc-speaker.jar").toString(), 280, 60)));
            try (VirtualComputer computer = VirtualComputer.create(config, appSettings,
                    new ApplicationApiImpl(new ContextPoolImpl(0), dialogs, gui))) {
                ViewComputerDialog dialog = createDialog(computer, appSettings, gui);
                showDialog(dialog);
                JTabbedPane tabs = findComponent(dialog, JTabbedPane.class, pane -> true);
                runOnEdt(() -> tabs.setSelectedIndex(tabs.indexOfTab("Abstract schema")));
                SchemaPreviewPanel preview = findComponent(dialog, SchemaPreviewPanel.class, panel -> true);

                runOnEdt(() -> {
                    Schema expected = new Schema(config, appSettings);
                    expected.getAllElements().get(0).setDescriptorTitle("8080 CPU", false);
                    expected.getAllElements().get(1).setDescriptorTitle("PC Speaker", false);
                    assertArrayEquals(schemaPixels(new SchemaPreviewPanel(expected, dialogs)), schemaPixels(preview));
                });
            }
        }
    }

    private static int[] schemaPixels(SchemaPreviewPanel panel) {
        panel.setSize(400, 200);
        BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            panel.paintComponent(graphics);
        } finally {
            graphics.dispose();
        }
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static net.emustudio.emulib.plugin.PluginDescriptor descriptor(
            String type, String title, String version, String copyright, String url) throws IOException {
        return descriptor(type, title, version, copyright, url, title + " purpose");
    }

    private static net.emustudio.emulib.plugin.PluginDescriptor descriptor(
            String type, String title, String version, String copyright, String url, String description) throws IOException {
        return net.emustudio.emulib.plugin.PluginDescriptor.parse(new java.io.StringReader(
                "pluginClass = \"example.Root\"\ntype = \"" + type + "\"\ntitle = \"" + title
                        + "\"\nversion = \"" + version + "\"\ncopyright = \"" + copyright + "\"\ndescription = \""
                        + description.replace("\n", "\\n") + "\"\ndocumentationUrl = \"" + url + "\""));
    }

    @Test
    public void dialogShowsCpuInfoByDefault() throws Exception {
        try (ComputerConfig computerConfig = createComputerConfig()) {
            DialogFixture fixture = createFixture(computerConfig);
            ViewComputerDialog dialog = createDialog(fixture.computer, fixture.appSettings);

            showDialog(dialog);

            JComboBox<?> deviceCombo = findComponent(dialog, JComboBox.class, combo -> true);
            JTextArea description = findComponent(dialog, JTextArea.class, area -> true);
            JButton documentation = findComponent(dialog, JButton.class, button -> "User documentation".equals(button.getText()));

            assertFalse(onEdt(deviceCombo::isVisible));
            assertEquals("CPU description", onEdt(description::getText));
            findLabel(dialog, "Demo computer");
            JLabel title = findLabel(dialog, "Z80 CPU");
            findLabel(dialog, "cpu.jar");
            JLabel version = findLabel(dialog, "1.0");
            JLabel copyright = findLabel(dialog, "CPU copyright");
            findLabel(dialog, "CPU information");

            runOnEdt(() -> {
                int titleY = SwingUtilities.convertPoint(title, 0, 0, dialog).y;
                int versionY = SwingUtilities.convertPoint(version, 0, 0, dialog).y;
                int copyrightY = SwingUtilities.convertPoint(copyright, 0, 0, dialog).y;
                int descriptionY = SwingUtilities.convertPoint(description, 0, 0, dialog).y;
                int documentationY = SwingUtilities.convertPoint(documentation, 0, 0, dialog).y;
                assertTrue("Plugin metadata should follow the title", titleY < versionY);
                assertTrue("Description should follow the plugin metadata", copyrightY < descriptionY);
                assertTrue("Documentation should follow the description", descriptionY < documentationY);
            });
        }
    }

    @Test
    public void deviceToolbarSwitchesToSelectedDeviceInfo() throws Exception {
        try (ComputerConfig computerConfig = createComputerConfig()) {
            DialogFixture fixture = createFixture(computerConfig);
            ViewComputerDialog dialog = createDialog(fixture.computer, fixture.appSettings);

            showDialog(dialog);
            JButton documentation = findComponent(dialog, JButton.class, button -> "User documentation".equals(button.getText()));
            triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));

            JComboBox<?> deviceCombo = findComponent(dialog, JComboBox.class, combo -> true);
            JTextArea description = findComponent(dialog, JTextArea.class, area -> true);

            assertTrue(onEdt(deviceCombo::isVisible));
            assertFalse(onEdt(documentation::isVisible));
            assertEquals(0, onEdt(deviceCombo::getSelectedIndex).intValue());
            assertEquals(DEVICE_DESCRIPTION, onEdt(description::getText));
            findLabel(dialog, "Terminal");
            findLabel(dialog, "device.jar");
            findLabel(dialog, "2.0");
            findLabel(dialog, "Device copyright");
            findLabel(dialog, "Device information");
        }
    }

    @Test
    public void documentationOpensTheSelectedPluginsGuide() throws Exception {
        try (ComputerConfig computerConfig = createComputerConfig()) {
            DialogFixture fixture = createFixture(computerConfig);
            Device device = fixture.computer.getDevices().get(0);
            when(fixture.computer.getPluginDescriptor(device)).thenReturn(Optional.of(
                    descriptor("device", "Terminal", "2.0", "Device copyright", DEVICE_DOCS, DEVICE_DESCRIPTION)));
            EmuStudioGui gui = spy(new EmuStudioGui());
            doNothing().when(gui).openWebPage(any(), anyString(), anyString());
            ViewComputerDialog dialog = createDialog(fixture.computer, fixture.appSettings, gui);
            showDialog(dialog);

            JButton documentation = findComponent(dialog, JButton.class, button -> "User documentation".equals(button.getText()));
            triggerButton(documentation);
            verify(gui).openWebPage(dialog, "User documentation", CPU_DOCS);

            triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));
            assertTrue(onEdt(documentation::isVisible));
            triggerButton(documentation);
            verify(gui).openWebPage(dialog, "User documentation", DEVICE_DOCS);

            when(fixture.computer.getPluginDescriptor(device)).thenReturn(Optional.of(
                    descriptor("device", "Terminal", "2.0", "Device copyright", DEVICE_DOCS,
                            DEVICE_DESCRIPTION + "\nMore about the device.")));
            triggerButton(findToggleButtonByTooltip(dialog, "CPU information"));
            triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));
            assertTrue(onEdt(documentation::isVisible));
            triggerButton(documentation);
            verify(gui, times(2)).openWebPage(dialog, "User documentation", DEVICE_DOCS);
        }
    }

    @Test
    public void descriptionUsesNaturalShortHeightAndScrollsLongContent() throws Exception {
        try (ComputerConfig computerConfig = createComputerConfig()) {
            DialogFixture fixture = createFixture(computerConfig);
            Device device = fixture.computer.getDevices().get(0);
            when(fixture.computer.getPluginDescriptor(device)).thenReturn(Optional.of(
                    descriptor("device", "Terminal", "2.0", "Device copyright", "",
                            "Long plugin description with enough words to wrap across the available width. ".repeat(200))));
            ViewComputerDialog dialog = createDialog(fixture.computer, fixture.appSettings);
            showDialog(dialog);
            JTextArea description = findComponent(dialog, JTextArea.class, area -> true);
            JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, description);
            Container section = onEdt(scroll::getParent);
            runOnEdt(dialog::validate);
            int shortHeight = onEdt(scroll::getHeight);
            assertTrue("One-line descriptions should stay compact", shortHeight < 60);

            runOnEdt(() -> {
                int sectionHeight = section.getHeight();
                dialog.setSize(dialog.getWidth(), dialog.getHeight() + 150);
                dialog.validate();
                assertEquals("Description border should follow the bottom of the tab", sectionHeight + 150, section.getHeight());
                assertEquals("Resizing should keep short descriptions compact", shortHeight, scroll.getHeight());
            });

            triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));
            runOnEdt(dialog::validate);
            int longHeight = onEdt(scroll::getHeight);
            assertTrue("Long descriptions should get more room", longHeight > shortHeight);
            assertTrue("Long descriptions must remain bounded", longHeight <= 240);
            assertTrue("Overflow must remain scrollable", onEdt(() ->
                    scroll.getVerticalScrollBar().getMaximum() > scroll.getVerticalScrollBar().getVisibleAmount()));

            triggerButton(findToggleButtonByTooltip(dialog, "CPU information"));
            runOnEdt(dialog::validate);
            assertTrue("Returning to short content should shrink the description", onEdt(scroll::getHeight) < 60);
        }
    }

    private ViewComputerDialog createDialog(VirtualComputer computer, AppSettings appSettings) {
        return createDialog(computer, appSettings, new EmuStudioGui());
    }

    private ViewComputerDialog createDialog(VirtualComputer computer, AppSettings appSettings, EmuStudioGui gui) {
        return onEdt(() -> {
            ViewComputerDialog dialog = new ViewComputerDialog(
                    new JFrame(), computer, appSettings, mock(Dialogs.class), gui
            );
            dialog.setModal(false);
            return dialog;
        });
    }

    private DialogFixture createFixture(ComputerConfig computerConfig) throws IOException {
        AppSettings appSettings = new AppSettings(Config.inMemory(), false);

        computerConfig.setCPU(pluginConfig("cpu", PLUGIN_TYPE.CPU, "cpu.jar", 10, 10));
        computerConfig.setDevices(List.of(pluginConfig("device", PLUGIN_TYPE.DEVICE, "device.jar", 40, 40)));

        CPU cpu = mockCpu();
        Device device = mock(Device.class);

        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.getComputerConfig()).thenReturn(computerConfig);
        when(computer.getCompiler()).thenReturn(Optional.empty());
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of(device));
        when(computer.getPluginDescriptor(cpu)).thenReturn(Optional.of(
                descriptor("cpu", "Z80 CPU", "1.0", "CPU copyright", CPU_DOCS, "CPU description")));
        when(computer.getPluginDescriptor(device)).thenReturn(Optional.of(
                descriptor("device", "Terminal", "2.0", "Device copyright", "", DEVICE_DESCRIPTION)));

        return new DialogFixture(computer, appSettings);
    }

    private ComputerConfig createComputerConfig() throws IOException {
        FileConfig config = FileConfig.of(temporaryFolder.newFile("view-computer.toml"));
        config.set("name", "Demo computer");
        return new ComputerConfig(config);
    }

    private PluginConfig pluginConfig(String id, PLUGIN_TYPE type, String pluginFile, int x, int y) {
        return PluginConfig.create(id, type, id, pluginFile, SchemaPoint.of(x, y), Config.inMemory());
    }

    private static final class DialogFixture {
        private final VirtualComputer computer;
        private final AppSettings appSettings;

        private DialogFixture(VirtualComputer computer, AppSettings appSettings) {
            this.computer = computer;
            this.appSettings = appSettings;
        }
    }
}
