/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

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
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.TestCpu.mockCpu;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ViewComputerDialogTest extends AbstractSwingTest {
    private static final String CPU_DOCS = "https://example.org/cpu-guide";
    private static final String DEVICE_DOCS = "https://example.net/device-guide#setup";
    private static final String DEVICE_DESCRIPTION = "Device description\n\nhttps://example.net/background";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AppSettings appSettings = new AppSettings(Config.inMemory(), false);
    private final CPU cpu = mockCpu();
    private final Device device = mock(Device.class);
    private final VirtualComputer computer = mock(VirtualComputer.class);
    private ComputerConfig computerConfig;

    @Before
    public void setUp() throws IOException {
        FileConfig config = FileConfig.of(temporaryFolder.newFile("view-computer.toml"));
        config.set("name", "Demo computer");
        computerConfig = new ComputerConfig(config);
        computerConfig.setCPU(pluginConfig("cpu", PLUGIN_TYPE.CPU, "cpu.jar", 10, 10));
        computerConfig.setDevices(List.of(pluginConfig("device", PLUGIN_TYPE.DEVICE, "device.jar", 40, 40)));
        when(computer.getComputerConfig()).thenReturn(computerConfig);
        when(computer.getCompiler()).thenReturn(Optional.empty());
        when(computer.getCPU()).thenReturn(Optional.of(cpu));
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of(device));
        describe(cpu, "cpu", "Z80 CPU", "1.0", "CPU copyright", CPU_DOCS, "CPU description");
        describe(device, "device", "Terminal", "2.0", "Device copyright", "", DEVICE_DESCRIPTION);
    }

    @After
    public void closeComputerConfig() {
        computerConfig.close();
    }

    @Test
    public void cpuInformationIsShownByDefaultInReadingOrder() {
        ViewComputerDialog dialog = dialog(computer, new EmuStudioGui());

        JTextArea description = findComponent(dialog, JTextArea.class, area -> true);
        JButton documentation = findButton(dialog, "User documentation");
        JLabel title = findLabel(dialog, "Z80 CPU");
        JLabel version = findLabel(dialog, "1.0");
        JLabel copyright = findLabel(dialog, "CPU copyright");
        findLabel(dialog, "Demo computer");
        findLabel(dialog, "cpu.jar");
        findLabel(dialog, "CPU information");
        assertFalse(onEdt(findComponent(dialog, JComboBox.class, combo -> true)::isVisible));
        assertEquals("CPU description", onEdt(description::getText));
        assertTrue("Plugin metadata should follow the title", top(dialog, title) < top(dialog, version));
        assertTrue("Description should follow the plugin metadata", top(dialog, copyright) < top(dialog, description));
        assertTrue("Documentation should follow the description", top(dialog, description) < top(dialog, documentation));
    }

    @Test
    public void devicesToggleShowsTheSelectedDeviceAndOffersDocumentationOnlyWhenItHasAUrl() throws Exception {
        EmuStudioGui gui = spy(new EmuStudioGui());
        doNothing().when(gui).openWebPage(any(), anyString(), anyString());
        ViewComputerDialog dialog = dialog(computer, gui);
        JButton documentation = findButton(dialog, "User documentation");
        JComboBox<?> deviceCombo = findComponent(dialog, JComboBox.class, combo -> true);

        // CPU documentation opens its guide
        triggerButton(documentation);

        verify(gui).openWebPage(dialog, "User documentation", CPU_DOCS);

        // The device has no guide yet
        triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));

        assertTrue(onEdt(deviceCombo::isVisible));
        assertEquals(0, onEdt(deviceCombo::getSelectedIndex).intValue());
        assertEquals(DEVICE_DESCRIPTION, onEdt(findComponent(dialog, JTextArea.class, area -> true)::getText));
        for (String label : List.of("Terminal", "device.jar", "2.0", "Device copyright", "Device information")) {
            findLabel(dialog, label);
        }
        assertFalse(onEdt(documentation::isVisible));

        // Showing the device again picks up its new guide
        describe(device, "device", "Terminal", "2.0", "Device copyright", DEVICE_DOCS, DEVICE_DESCRIPTION);
        triggerButton(findToggleButtonByTooltip(dialog, "CPU information"));
        triggerButton(findToggleButtonByTooltip(dialog, "Devices information"));
        triggerButton(documentation);

        assertTrue(onEdt(documentation::isVisible));
        assertEquals(DEVICE_DOCS, onEdt(documentation::getToolTipText));
        verify(gui).openWebPage(dialog, "User documentation", DEVICE_DOCS);
    }

    @Test
    public void pluginWithoutDescriptorIsReportedAsUnavailable() {
        when(computer.getPluginDescriptor(cpu)).thenReturn(Optional.empty());

        ViewComputerDialog dialog = dialog(computer, new EmuStudioGui());

        findLabel(dialog, "Plug-in is not available. Please select another one.");
        assertFalse(onEdt(findComponent(dialog, JTextArea.class, area -> true)::isVisible));
        assertFalse(onEdt(findButton(dialog, "User documentation")::isVisible));
    }

    @Test
    public void abstractSchemaShowsLoadedPluginTitles() throws Exception {
        Path installation = Path.of(System.getProperty("emustudio.test.installation"));
        Dialogs dialogs = mock(Dialogs.class);
        EmuStudioGui gui = new EmuStudioGui();
        computerConfig.setCPU(pluginConfig("cpu", PLUGIN_TYPE.CPU, installation.resolve("cpu/8080-cpu.jar").toString(), 80, 60));
        computerConfig.setDevices(List.of(pluginConfig("speaker", PLUGIN_TYPE.DEVICE,
                installation.resolve("device/pc-speaker.jar").toString(), 280, 60)));
        try (VirtualComputer loaded = VirtualComputer.create(computerConfig, appSettings,
                new ApplicationApiImpl(new ContextPoolImpl(0), dialogs, gui))) {
            ViewComputerDialog dialog = dialog(loaded, gui);
            JTabbedPane tabs = findComponent(dialog, JTabbedPane.class, pane -> true);

            runOnEdt(() -> tabs.setSelectedIndex(tabs.indexOfTab("Abstract schema")));

            int[] expected = onEdt(() -> {
                Schema schema = new Schema(computerConfig, appSettings);
                schema.getAllElements().get(0).setDescriptorTitle("8080 CPU", false);
                schema.getAllElements().get(1).setDescriptorTitle("PC Speaker", false);
                return schemaPixels(new SchemaPreviewPanel(schema, dialogs));
            });
            SchemaPreviewPanel preview = findComponent(dialog, SchemaPreviewPanel.class, panel -> true);
            assertArrayEquals(expected, onEdt(() -> schemaPixels(preview)));
        }
    }

    @Test
    public void descriptionUsesNaturalShortHeightAndScrollsLongContent() throws Exception {
        describe(device, "device", "Terminal", "2.0", "Device copyright", "",
                "Long plugin description with enough words to wrap across the available width. ".repeat(200));
        ViewComputerDialog dialog = dialog(computer, new EmuStudioGui());
        JTextArea description = findComponent(dialog, JTextArea.class, area -> true);
        JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, description);
        Container section = onEdt(scroll::getParent);
        runOnEdt(dialog::validate);
        int shortHeight = onEdt(scroll::getHeight);
        int sectionHeight = onEdt(section::getHeight);

        runOnEdt(() -> {
            dialog.setSize(dialog.getWidth(), dialog.getHeight() + 150);
            dialog.validate();
        });

        assertTrue("One-line descriptions should stay compact", shortHeight < 60);
        assertEquals("Description border should follow the bottom of the tab", sectionHeight + 150,
                onEdt(section::getHeight).intValue());
        assertEquals("Resizing should keep short descriptions compact", shortHeight, onEdt(scroll::getHeight).intValue());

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

    private ViewComputerDialog dialog(VirtualComputer computer, EmuStudioGui gui) {
        JFrame parent = showFrame(onEdt(JFrame::new));
        ViewComputerDialog dialog = onEdt(() -> new ViewComputerDialog(parent, computer, appSettings, mock(Dialogs.class), gui));
        runOnEdt(() -> dialog.setModal(false));
        showDialog(dialog);
        return dialog;
    }

    private void describe(Plugin plugin, String type, String title, String version, String copyright, String url,
                          String description) throws IOException {
        PluginDescriptor descriptor = PluginDescriptor.parse(new StringReader(
                "pluginClass = \"example.Root\"\ntype = \"" + type + "\"\ntitle = \"" + title
                        + "\"\nversion = \"" + version + "\"\ncopyright = \"" + copyright + "\"\ndescription = \""
                        + description.replace("\n", "\\n") + "\"\ndocumentationUrl = \"" + url + "\""));
        when(computer.getPluginDescriptor(plugin)).thenReturn(Optional.of(descriptor));
    }

    private int top(Dialog dialog, Component component) {
        return onEdt(() -> SwingUtilities.convertPoint(component, 0, 0, dialog).y);
    }

    private static PluginConfig pluginConfig(String id, PLUGIN_TYPE type, String pluginFile, int x, int y) {
        return PluginConfig.create(id, type, id, pluginFile, SchemaPoint.of(x, y), Config.inMemory());
    }

    private static int[] schemaPixels(SchemaPreviewPanel panel) {
        panel.setSize(400, 200);
        BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        panel.paintComponent(graphics);
        graphics.dispose();
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }
}
