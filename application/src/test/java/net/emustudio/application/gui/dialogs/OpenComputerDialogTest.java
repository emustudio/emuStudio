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
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
    @SuppressWarnings("unchecked")
    public void openIsTheDefaultButtonAndRefusesToOpenWithoutASelectedComputer() throws Exception {
        Dialogs dialogs = mock(Dialogs.class);
        Consumer<ComputerConfig> selectComputer = mock(Consumer.class);
        OpenComputerDialog dialog = dialog(dialogs, selectComputer);
        JButton open = findButton(dialog, "Open");
        runOnEdt(findComponent(dialog, JList.class, list -> true)::clearSelection);

        triggerButton(open);

        assertSame(open, onEdt(() -> dialog.getRootPane().getDefaultButton()));
        verify(dialogs).showError("A computer has to be selected!", "Open computer");
        verifyNoInteractions(selectComputer);
    }

    @Test
    public void exitButtonClosesTheDialog() throws Exception {
        OpenComputerDialog dialog = dialog();

        triggerButton(findButton(dialog, "Exit"));

        assertFalse(onEdt(dialog::isDisplayable));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void openButtonLabelMeetsContrastInEveryButtonStateOfBothThemes() {
        LookAndFeel previous = onEdt(UIManager::getLookAndFeel);
        List<String> failures = new ArrayList<>();
        try {
            for (LookAndFeel theme : List.of(new FlatLightLaf(), new FlatDarkLaf())) {
                runOnEdt(() -> {
                    try {
                        UIManager.setLookAndFeel(theme);
                    } catch (UnsupportedLookAndFeelException e) {
                        throw new IllegalStateException(e);
                    }
                    OpenComputerDialog dialog = new OpenComputerDialog(new AppSettings(Config.inMemory(), false),
                            mock(Dialogs.class), mock(Consumer.class), new EmuStudioGui(), List.of());
                    JButton button = dialog.getRootPane().getDefaultButton();
                    for (String state : List.of("", "hover", "pressed")) {
                        double contrast = defaultButtonContrast(button, state);
                        if (contrast < 4.5) failures.add(theme.getName() + " " + state + " contrast was " + contrast);
                    }
                    dialog.dispose();
                });
            }
        } finally {
            onEdt(() -> {
                UIManager.setLookAndFeel(previous);
                return null;
            });
        }

        assertEquals(List.of(), failures);
    }

    @Test
    public void tallWindowsGiveConfigurationMoreOfThePreviewHeightAndTheDividerStaysMovable() throws Exception {
        for (Dimension size : List.of(new Dimension(900, 650), new Dimension(1400, 1600))) {
            OpenComputerDialog dialog = dialog();
            runOnEdt(() -> dialog.setSize(size));
            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);

            openAndLayOut(dialog);

            int availableHeight = onEdt(() -> split.getHeight() - split.getDividerSize());
            double schemaShare = size.height == 650 ? 0.75 : 0.60;
            assertTrue(availableHeight > 0);
            assertEquals(schemaShare * availableHeight, onEdt(() -> split.getTopComponent().getHeight()), 1.0);
            runOnEdt(() -> split.setDividerLocation(150));
            assertEquals(150, onEdt(split::getDividerLocation).intValue());
        }
    }

    @Test
    public void computerListFitsBuiltInLengthNames() throws Exception {
        Path configFile = temporaryFolder.newFile("long-name.toml").toPath();
        Files.writeString(configFile, "name = 'Random-Access Stored Program (RASP)'\n");
        try (ComputerConfig computer = ComputerConfig.load(configFile)) {
            OpenComputerDialog dialog = dialog();
            JList<ComputerConfig> computerList = listComputers(dialog, computer);
            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.HORIZONTAL_SPLIT);
            runOnEdt(() -> split.setDividerLocation(230));

            openAndLayOut(dialog);

            int actual = onEdt(() -> computerList.getParent().getWidth());
            int preferred = onEdt(() -> computerList.getPreferredSize().width);
            assertTrue("Computer list width " + actual + " is smaller than the required " + preferred, actual >= preferred);
        }
    }

    @Test
    public void previewShowsDescriptorTitlesAndMarksMissingPluginsUnavailable() throws Exception {
        Path speaker = Path.of(System.getProperty("emustudio.test.installation")).resolve("device/pc-speaker.jar");
        Path missing = temporaryFolder.getRoot().toPath().resolve("missing.jar");
        try (ComputerConfig computer = ComputerConfig.create("Test computer", missing.resolveSibling("computer.toml"))) {
            computer.setDevices(List.of(
                    PluginConfig.create("speaker", PLUGIN_TYPE.DEVICE, "pc-speaker", speaker.toString(),
                            SchemaPoint.of(80, 60), Config.inMemory()),
                    PluginConfig.create("missing", PLUGIN_TYPE.DEVICE, "missing", missing.toString(),
                            SchemaPoint.of(280, 60), Config.inMemory())));
            Dialogs dialogs = mock(Dialogs.class);
            OpenComputerDialog dialog = dialog(dialogs, computerConfig -> { });
            SchemaPreviewPanel preview = findComponent(dialog, SchemaPreviewPanel.class, panel -> true);
            JList<ComputerConfig> computerList = listComputers(dialog, computer);

            runOnEdt(() -> computerList.setSelectedIndex(0));

            int[] expected = onEdt(() -> {
                Schema schema = new Schema(computer, new AppSettings(Config.inMemory(), false));
                schema.getAllElements().get(0).setDescriptorTitle("PC Speaker", false);
                schema.getAllElements().get(1).setDescriptorTitle("Plugin unavailable", true);
                return schemaPixels(new SchemaPreviewPanel(schema, dialogs));
            });
            assertArrayEquals(expected, onEdt(() -> schemaPixels(preview)));
        }
    }

    @Test
    public void selectionShowsReadOnlyPluginTablesAndClearsThemOnDeselectOrUpdate() throws Exception {
        Path configFile = temporaryFolder.newFile("computer.toml").toPath();
        String toml = "name = 'Test computer'\n"
                + pluginConfig("CPU", "cpu", "test-cpu", "speed = 1000\n# hidden = true\n")
                + pluginConfig("MEMORY", "memory", "test-memory", "banks = [1, 2]\n[MEMORY.settings.options]\nenabled = true\n")
                + pluginConfig("COMPILER", "compiler", "test-compiler", "")
                + pluginConfig("[DEVICE]", "input", "tape", "editable = false\n")
                + pluginConfig("[DEVICE]", "output", "tape", "editable = true\n")
                + "[[connections]]\nfrom = 'cpu'\nto = 'memory'\nbidirectional = true\npoints = []\n";
        Files.writeString(configFile, toml);
        try (ComputerConfig computer = ComputerConfig.load(configFile)) {
            OpenComputerDialog dialog = dialog();
            JList<ComputerConfig> computerList = listComputers(dialog, computer);
            JSplitPane split = findComponent(dialog, JSplitPane.class,
                    pane -> pane.getOrientation() == JSplitPane.VERTICAL_SPLIT);
            JPanel configuration = onEdt(() -> (JPanel) ((JScrollPane) split.getBottomComponent()).getViewport().getView());

            runOnEdt(() -> {
                computerList.setSelectedIndex(0);
                dialog.validate();
            });

            List<JTable> tables = onEdt(() -> Arrays.stream(configuration.getComponents())
                    .filter(JTable.class::isInstance).map(JTable.class::cast).collect(Collectors.toList()));
            assertEquals(10, onEdt(configuration::getComponentCount).intValue());
            assertEquals(List.of("CPU", "Memory", "Compiler", "Device (tape)", "Device (tape)"),
                    tables.stream().map(Component::getName).collect(Collectors.toList()));
            assertEquals(List.of("name=test-cpu", "path=test-cpu.jar", "speed=1000"), rows(tables.get(0)));
            assertEquals(List.of("name=test-memory", "path=test-memory.jar", "banks=[1, 2]", "options.enabled=true"),
                    rows(tables.get(1)));
            assertEquals(List.of("name=test-compiler", "path=test-compiler.jar"), rows(tables.get(2)));
            assertEquals("editable=false", rows(tables.get(3)).get(2));
            assertEquals("editable=true", rows(tables.get(4)).get(2));
            for (JTable table : tables) assertReadOnlyHeaderlessTableWithRoomForValues(table);
            assertEquals(toml, Files.readString(configFile));

            runOnEdt(computerList::clearSelection);

            assertEquals(0, onEdt(configuration::getComponentCount).intValue());

            runOnEdt(() -> {
                computerList.setSelectedIndex(0);
                dialog.update();
            });

            assertEquals(0, onEdt(configuration::getComponentCount).intValue());
        }
    }

    private OpenComputerDialog dialog() throws Exception {
        return dialog(mock(Dialogs.class), computer -> { });
    }

    private OpenComputerDialog dialog(Dialogs dialogs, Consumer<ComputerConfig> selectComputer) throws Exception {
        List<ComputerConfig> configurations = ConfigFiles.loadConfigurations();
        OpenComputerDialog dialog = onEdt(() -> new OpenComputerDialog(new AppSettings(Config.inMemory(), false),
                dialogs, selectComputer, new EmuStudioGui(), configurations));
        runOnEdt(() -> dialog.setModal(false));
        showDialog(dialog);
        return dialog;
    }

    @SuppressWarnings("unchecked")
    private JList<ComputerConfig> listComputers(OpenComputerDialog dialog, ComputerConfig computer) {
        JList<ComputerConfig> computerList = (JList<ComputerConfig>) findComponent(dialog, JList.class, list -> true);
        runOnEdt(() -> {
            DefaultListModel<ComputerConfig> model = new DefaultListModel<>();
            model.addElement(computer);
            computerList.setModel(model);
        });
        return computerList;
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

    private static double defaultButtonContrast(JButton button, String state) {
        String backgroundKey = "Button.default." + (state.isEmpty() ? "background" : state + "Background");
        String foregroundKey = "default." + (state.isEmpty() ? "foreground" : state + "Foreground");
        Color background = FlatUIUtils.deriveColor(UIManager.getColor(backgroundKey),
                UIManager.getColor("Button.default.background"));
        Color foreground = (Color) ((FlatStylingSupport.StyleableUI) button.getUI()).getStyleableValue(button, foregroundKey);
        assertNotNull(foregroundKey, foreground);
        double text = ColorFunctions.luma(foreground);
        double fill = ColorFunctions.luma(background);
        return (Math.max(text, fill) + 0.05) / (Math.min(text, fill) + 0.05);
    }

    private static int[] schemaPixels(SchemaPreviewPanel panel) {
        panel.setSize(400, 200);
        BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        panel.paintComponent(graphics);
        graphics.dispose();
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static String pluginConfig(String section, String id, String name, String settings) {
        String type = section.replace("[", "").replace("]", "");
        return "[" + section + "]\nid = '" + id + "'\nname = '" + name + "'\npath = '" + name
                + ".jar'\ntype = '" + type + "'\nschemaPoint = '80,60'\n[" + type + ".settings]\n" + settings;
    }

    private List<String> rows(JTable table) {
        return onEdt(() -> {
            List<String> rows = new ArrayList<>();
            for (int row = 0; row < table.getRowCount(); row++) rows.add(table.getValueAt(row, 0) + "=" + table.getValueAt(row, 1));
            return rows;
        });
    }

    private void assertReadOnlyHeaderlessTableWithRoomForValues(JTable table) {
        runOnEdt(() -> {
            int keyWidth = table.getColumnModel().getColumn(0).getWidth();
            assertTrue(table.isVisible());
            assertNull(table.getTableHeader());
            assertTrue("Setting names should fit in the key column",
                    keyWidth >= table.getFontMetrics(table.getFont()).stringWidth("outputInterruptVector"));
            assertTrue("Values should have more room", table.getColumnModel().getColumn(1).getWidth() > keyWidth);
            for (int row = 0; row < table.getRowCount(); row++) {
                assertFalse(table.isCellEditable(row, 0));
                assertFalse(table.isCellEditable(row, 1));
            }
        });
    }
}
