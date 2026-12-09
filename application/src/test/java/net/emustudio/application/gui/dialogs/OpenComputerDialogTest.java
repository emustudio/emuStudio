/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.ui.FlatStylingSupport;
import com.formdev.flatlaf.ui.FlatUIUtils;
import com.formdev.flatlaf.util.ColorFunctions;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class OpenComputerDialogTest extends AbstractSwingTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void dialogUsesApplicationIconAtBothResolutions() throws IOException {
        OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));

        assertEquals(List.of(22, 44), onEdt(() -> dialog.getIconImages().stream()
                .map(image -> image.getWidth(null))
                .collect(Collectors.toList())));
    }

    @Test
    public void openButtonRequiresSelectedComputer() throws IOException {
        Dialogs dialogs = mock(Dialogs.class);
        Consumer<ComputerConfig> selectComputer = mock(Consumer.class);
        OpenComputerDialog dialog = createDialog(dialogs, selectComputer);

        showDialog(dialog);

        JList<?> computerList = findComponent(dialog, JList.class, list -> true);
        runOnEdt(computerList::clearSelection);
        JButton openButton = findButton(dialog, "Open");
        assertSame(openButton, onEdt(() -> dialog.getRootPane().getDefaultButton()));
        triggerButton(openButton);

        verify(dialogs).showError("A computer has to be selected!", "Open computer");
        verifyNoInteractions(selectComputer);
    }

    @Test
    public void openButtonLabelMeetsContrastInEachButtonState() {
        onEdt(() -> {
            EmuStudioGui gui = new EmuStudioGui();
            LookAndFeel previous = UIManager.getLookAndFeel();
            try {
                for (LookAndFeel theme : List.of(new FlatLightLaf(), new FlatDarkLaf())) {
                    UIManager.setLookAndFeel(theme);
                    AppSettings settings = new AppSettings(Config.inMemory(), false);
                    OpenComputerDialog dialog = new OpenComputerDialog(settings, mock(Dialogs.class),
                            mock(Consumer.class), gui, List.of());
                    try {
                        JButton button = dialog.getRootPane().getDefaultButton();
                        var style = (FlatStylingSupport.StyleableUI) button.getUI();
                        Color normal = UIManager.getColor("Button.default.background");
                        for (String state : List.of("", "hover", "pressed")) {
                            String backgroundKey = "Button.default."
                                    + (state.isEmpty() ? "background" : state + "Background");
                            String foregroundKey = "default." + (state.isEmpty() ? "foreground" : state + "Foreground");
                            Color background = FlatUIUtils.deriveColor(UIManager.getColor(backgroundKey), normal);
                            Color foreground = (Color) style.getStyleableValue(button, foregroundKey);
                            assertNotNull(foregroundKey, foreground);
                            double text = ColorFunctions.luma(foreground);
                            double fill = ColorFunctions.luma(background);
                            double contrast = (Math.max(text, fill) + 0.05) / (Math.min(text, fill) + 0.05);
                            assertTrue(theme.getName() + " " + foregroundKey + " contrast was " + contrast,
                                    contrast >= 4.5);
                        }
                    } finally {
                        dialog.dispose();
                    }
                }
            } finally {
                UIManager.setLookAndFeel(previous);
            }
            return null;
        });
    }

    @Test
    public void exitButtonClosesDialog() throws IOException {
        OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));

        showDialog(dialog);
        triggerButton(findButton(dialog, "Exit"));

        assertFalse(onEdt(dialog::isDisplayable));
    }

    @Test
    public void tallWindowsGiveConfigurationMoreOfThePreviewHeight() throws IOException, InterruptedException {
        for (Dimension size : List.of(new Dimension(900, 650), new Dimension(1400, 1600))) {
            OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));
            showDialog(dialog);
            runOnEdt(() -> dialog.setSize(size));
            openAndLayOut(dialog);

            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);
            runOnEdt(() -> {
                int availableHeight = split.getHeight() - split.getDividerSize();
                assertTrue(availableHeight > 0);
                double schemaShare = size.height == 650 ? 0.75 : 0.60;
                assertEquals(schemaShare * availableHeight, split.getTopComponent().getHeight(), 1.0);
                split.setDividerLocation(150);
                assertEquals(150, split.getDividerLocation());
            });
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void initialComputerListFitsBuiltInLengthNames() throws IOException, InterruptedException {
        Path configFile = temporaryFolder.newFile("long-name.toml").toPath();
        Files.writeString(configFile, "name = 'Random-Access Stored Program (RASP)'\n");
        try (ComputerConfig computer = ComputerConfig.load(configFile)) {
            OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));
            showDialog(dialog);
            JList<ComputerConfig> computerList = (JList<ComputerConfig>) findComponent(dialog, JList.class, list -> true);
            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.HORIZONTAL_SPLIT);
            runOnEdt(() -> {
                DefaultListModel<ComputerConfig> model = new DefaultListModel<>();
                model.addElement(computer);
                computerList.setModel(model);
                split.setDividerLocation(230);
            });
            openAndLayOut(dialog);

            runOnEdt(() -> {
                int actual = computerList.getParent().getWidth();
                int preferred = computerList.getPreferredSize().width;
                assertTrue("Computer list width " + actual + " is smaller than the required " + preferred, actual >= preferred);
            });
        }
    }

    private void openAndLayOut(OpenComputerDialog dialog) throws InterruptedException {
        CountDownLatch opened = new CountDownLatch(1);
        runOnEdt(() -> {
            dialog.addWindowListener(new WindowAdapter() {
                @Override
                public void windowOpened(WindowEvent e) {
                    opened.countDown();
                }
            });
            dialog.setVisible(true);
        });
        assertTrue("Computer picker did not open", opened.await(5, TimeUnit.SECONDS));
        runOnEdt(dialog::validate);
    }

    @Test
    public void configurationIsBelowSchemaWithMovableDivider() throws IOException {
        OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));
        showDialog(dialog);

        JSplitPane split = findComponent(dialog, JSplitPane.class,
                pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);
        assertTrue(onEdt(() -> split.getTopComponent() instanceof JScrollPane));
        assertTrue(onEdt(() -> split.getBottomComponent() instanceof JScrollPane));
        runOnEdt(() -> split.setDividerLocation(150));
        assertEquals(150, (int) onEdt(split::getDividerLocation));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void previewShowsDescriptorTitleAndMarksMissingPluginUnavailable() throws IOException {
        Path installation = Path.of(System.getProperty("emustudio.test.installation"));
        Path speaker = installation.resolve("device/pc-speaker.jar");
        Path missing = temporaryFolder.getRoot().toPath().resolve("missing.jar");
        try (ComputerConfig computer = ComputerConfig.create("Test computer", missing.resolveSibling("computer.toml"))) {
            computer.setDevices(List.of(
                    PluginConfig.create("speaker", PLUGIN_TYPE.DEVICE, "pc-speaker", speaker.toString(),
                            SchemaPoint.of(80, 60), Config.inMemory()),
                    PluginConfig.create("missing", PLUGIN_TYPE.DEVICE, "missing", missing.toString(),
                            SchemaPoint.of(280, 60), Config.inMemory())));
            Dialogs dialogs = mock(Dialogs.class);
            OpenComputerDialog dialog = createDialog(dialogs, mock(Consumer.class));
            JList<ComputerConfig> computerList = (JList<ComputerConfig>) findComponent(dialog, JList.class, list -> true);
            SchemaPreviewPanel preview = findComponent(dialog, SchemaPreviewPanel.class, panel -> true);

            runOnEdt(() -> {
                DefaultListModel<ComputerConfig> model = new DefaultListModel<>();
                model.addElement(computer);
                computerList.setModel(model);
                computerList.setSelectedIndex(0);

                Schema expected = new Schema(computer, new AppSettings(Config.inMemory(), false));
                expected.getAllElements().get(0).setDescriptorTitle("PC Speaker", false);
                expected.getAllElements().get(1).setDescriptorTitle("Plugin unavailable", true);
                assertArrayEquals(schemaPixels(new SchemaPreviewPanel(expected, dialogs)), schemaPixels(preview));
            });
        }
    }

    private int[] schemaPixels(SchemaPreviewPanel panel) {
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

    @Test
    @SuppressWarnings("unchecked")
    public void selectionShowsReadOnlyPluginTablesAndClearsOldConfiguration() throws IOException {
        Path configFile = temporaryFolder.newFile("computer.toml").toPath();
        StringBuilder toml = new StringBuilder("name = 'Test computer'\n");
        toml.append(pluginConfig("CPU", "cpu", "test-cpu", "speed = 1000\n# hidden = true\n"));
        toml.append(pluginConfig("MEMORY", "memory", "test-memory",
                "banks = [1, 2]\n[MEMORY.settings.options]\nenabled = true\n"));
        toml.append(pluginConfig("COMPILER", "compiler", "test-compiler", ""));
        toml.append(pluginConfig("[DEVICE]", "input", "tape", "editable = false\n"));
        toml.append(pluginConfig("[DEVICE]", "output", "tape", "editable = true\n"));
        toml.append("[[connections]]\nfrom = 'cpu'\nto = 'memory'\nbidirectional = true\npoints = []\n");
        Files.writeString(configFile, toml);

        try (ComputerConfig computer = ComputerConfig.load(configFile)) {
            OpenComputerDialog dialog = createDialog(mock(Dialogs.class), mock(Consumer.class));
            showDialog(dialog);
            JList<ComputerConfig> computerList = (JList<ComputerConfig>) findComponent(dialog, JList.class, list -> true);
            DefaultListModel<ComputerConfig> model = new DefaultListModel<>();
            model.addElement(computer);
            runOnEdt(() -> {
                computerList.setModel(model);
                computerList.setSelectedIndex(0);
                dialog.validate();
            });

            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);
            JPanel configuration = onEdt(() -> (JPanel) ((JScrollPane) split.getBottomComponent()).getViewport().getView());
            List<JTable> tables = onEdt(() -> Arrays.stream(configuration.getComponents())
                    .filter(JTable.class::isInstance).map(JTable.class::cast).collect(Collectors.toList()));
            assertEquals(5, tables.size());
            assertEquals(10, (int) onEdt(configuration::getComponentCount));
            assertTrue(onEdt(() -> Arrays.stream(configuration.getComponents())
                    .allMatch(component -> component instanceof JLabel || component instanceof JTable)));
            assertTrue(onEdt(() -> tables.stream().allMatch(Component::isVisible)));
            assertEquals(Arrays.asList("CPU", "Memory", "Compiler", "Device (tape)", "Device (tape)"),
                    tables.stream().map(Component::getName).collect(Collectors.toList()));
            assertRow(tables.get(0), 0, "name", "test-cpu");
            assertRow(tables.get(0), 1, "path", "test-cpu.jar");
            assertRow(tables.get(0), 2, "speed", "1000");
            assertRow(tables.get(1), 2, "banks", "[1, 2]");
            assertRow(tables.get(1), 3, "options.enabled", "true");
            assertEquals(2, tables.get(2).getRowCount());
            assertRow(tables.get(3), 2, "editable", "false");
            assertRow(tables.get(4), 2, "editable", "true");
            for (JTable table : tables) {
                assertNull(table.getTableHeader());
                runOnEdt(() -> {
                    int keyWidth = table.getColumnModel().getColumn(0).getWidth();
                    int exampleKeyWidth = table.getFontMetrics(table.getFont()).stringWidth("outputInterruptVector");
                    assertTrue("Setting names should fit in the key column", keyWidth >= exampleKeyWidth);
                    assertTrue("Values should have more room", table.getColumnModel().getColumn(1).getWidth() > keyWidth);
                });
                for (int row = 0; row < table.getRowCount(); row++) {
                    assertFalse(table.isCellEditable(row, 0));
                    assertFalse(table.isCellEditable(row, 1));
                }
            }
            assertEquals(3, tables.get(0).getRowCount());
            assertEquals(toml.toString(), Files.readString(configFile));

            runOnEdt(computerList::clearSelection);
            assertEquals(0, (int) onEdt(configuration::getComponentCount));
            runOnEdt(() -> computerList.setSelectedIndex(0));
            runOnEdt(dialog::update);
            assertEquals(0, (int) onEdt(configuration::getComponentCount));
        }
    }

    private String pluginConfig(String section, String id, String name, String settings) {
        String type = section.replace("[", "").replace("]", "");
        return "[" + section + "]\nid = '" + id + "'\nname = '" + name + "'\npath = '" + name
                + ".jar'\ntype = '" + type + "'\nschemaPoint = '80,60'\n[" + type + ".settings]\n" + settings;
    }

    private void assertRow(JTable table, int row, String key, String value) {
        assertEquals(key, onEdt(() -> table.getValueAt(row, 0)));
        assertEquals(value, onEdt(() -> table.getValueAt(row, 1)));
    }

    private OpenComputerDialog createDialog(Dialogs dialogs, Consumer<ComputerConfig> selectComputer) throws IOException {
        AppSettings appSettings = new AppSettings(Config.inMemory(), false);
        List<ComputerConfig> configurations = ConfigFiles.loadConfigurations();
        return onEdt(() -> {
            OpenComputerDialog dialog = new OpenComputerDialog(appSettings, dialogs, selectComputer, new EmuStudioGui(), configurations);
            dialog.setModal(false);
            return dialog;
        });
    }
}
