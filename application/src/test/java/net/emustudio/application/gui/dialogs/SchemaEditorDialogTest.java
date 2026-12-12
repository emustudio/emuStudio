/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.virtualcomputer.JarCreator;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class SchemaEditorDialogTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Before
    public void openPackagedLibrary() {
        Path installation = Path.of(System.getProperty("emustudio.test.installation"));
        ConfigFiles.setBasePaths(temporary.getRoot().toPath(), installation);
    }

    @After
    public void restoreLibraryPath() {
        Path workingDirectory = Path.of(System.getProperty("user.dir"));
        ConfigFiles.setBasePaths(workingDirectory, workingDirectory);
    }

    @Test
    public void detailsScrollWhenNarrowAndCanBeResized() throws Exception {
        try (ComputerConfig config = createComputer("Terminal settings")) {
            Config settings = Config.inMemory();
            settings.set("inputFileName", "");
            config.setDevices(List.of(device("terminal", "vt100-terminal.jar", settings)));
            SchemaEditorDialog dialog = openEditor(config);
            select(dialog, dialog.getSchema().getAllElements().get(0));
            var details = findComponent(dialog, JScrollPane.class, pane -> "schemaDetails".equals(pane.getName()));
            var toggle = findComponent(dialog, JButton.class,
                    button -> "Collapse details".equals(button.getToolTipText()));
            var browse = findComponent(dialog, JButton.class, button -> "schemaBrowseFile".equals(button.getName()));

            int wideWidth = onEdt(() -> {
                var split = (JSplitPane) SwingUtilities.getAncestorOfClass(JSplitPane.class, details);
                assertNotNull(split);
                split.setDividerLocation(split.getMaximumDividerLocation() - 100);
                dialog.validate();
                var horizontal = details.getHorizontalScrollBar();
                assertTrue(horizontal.isVisible());
                horizontal.setValue(horizontal.getMaximum());
                int browseRight = SwingUtilities.convertPoint(browse, browse.getWidth(), 0, details.getViewport()).x;
                assertTrue(browse.isShowing() && browseRight > 0 && browseRight <= details.getViewport().getWidth());

                int narrowWidth = details.getWidth();
                split.setDividerLocation(split.getMinimumDividerLocation());
                dialog.validate();
                assertTrue(details.getWidth() > narrowWidth);
                assertFalse("Viewport " + details.getViewport().getExtentSize()
                                + ", content " + details.getViewport().getView().getPreferredSize()
                                + ", split " + split.getWidth() + ", divider " + split.getDividerLocation(),
                        horizontal.isVisible());
                return details.getWidth();
            });

            triggerButton(toggle);
            triggerButton(toggle);
            assertEquals(wideWidth, (int) onEdt(details::getWidth));
        }
    }

    @Test
    public void libraryShowsMatchesMismatchesAndUnverifiedChoicesAndPreviewsWiring() throws Exception {
        try (ComputerConfig config = createComputer("Altair wiring")) {
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory())));
            SchemaEditorDialog dialog = openEditor(config);
            Schema schema = dialog.getSchema();
            var canvas = findComponent(dialog, DrawingPanel.class, panel -> true);
            triggerButton(findButton(dialog, "+"));
            double enlarged = onEdt(canvas::zoom);
            triggerButton(findButton(dialog, "Fit"));
            assertTrue(onEdt(canvas::zoom) < enlarged);
            var details = findComponent(dialog, JScrollPane.class, pane -> "schemaDetails".equals(pane.getName()));
            JButton detailsToggle = findComponent(dialog, JButton.class,
                    button -> "Collapse details".equals(button.getToolTipText()));
            int detailsWidth = onEdt(() -> details.getParent().getWidth());
            Icon minus = onEdt(detailsToggle::getIcon);
            triggerButton(detailsToggle);
            runOnEdt(() -> {
                dialog.validate();
                assertFalse(details.isVisible());
                assertTrue(detailsToggle.isShowing());
                assertTrue(details.getParent().getWidth() < detailsWidth);
                assertEquals("Expand details", detailsToggle.getAccessibleContext().getAccessibleName());
                assertNotSame(minus, detailsToggle.getIcon());
            });
            triggerButton(detailsToggle);
            assertTrue(onEdt(details::isVisible));
            assertSame(minus, onEdt(detailsToggle::getIcon));
            var search = findComponent(dialog, JTextField.class, field -> "schemaPluginSearch".equals(field.getName()));
            JButton pluginsToggle = findComponent(dialog, JButton.class,
                    button -> "Collapse plugins".equals(button.getToolTipText()));
            triggerButton(pluginsToggle);
            assertFalse(onEdt(search::isShowing));
            assertEquals("Expand plugins", onEdt(pluginsToggle::getToolTipText));

            Element dcdd = schema.getAllElements().get(0);
            select(dialog, dcdd);
            findLabel(dialog, "⚠ Missing connection");
            triggerButton(findButton(dialog, "Find provider…"));
            assertTrue(onEdt(search::isShowing));
            assertEquals("Collapse plugins", onEdt(pluginsToggle::getToolTipText));

            JTree tree = findComponent(dialog, JTree.class, view -> "schemaPluginLibrary".equals(view.getName()));
            setText(search, "ssem cpu");
            TreePath mismatch = treeItem(tree, "SSEM CPU");
            assertFalse(onEdt(() -> render(tree, mismatch).isEnabled()));
            assertTrue(onEdt(() -> ((JLabel) render(tree, mismatch)).getText().contains("Context mismatch")));
            runOnEdt(() -> tree.setSelectionPath(mismatch));
            click(dialog, 300, 240);
            assertEquals(1, schema.getAllElements().size());

            select(dialog, dcdd);
            triggerButton(findButton(dialog, "Find provider…"));
            setText(search, "88-4pio");
            TreePath unknown = treeItem(tree, "88-PIO/4PIO");
            assertTrue(onEdt(() -> render(tree, unknown).isEnabled()));
            assertTrue(onEdt(() -> ((JLabel) render(tree, unknown)).getText().contains("Unverified")));
            runOnEdt(() -> tree.setSelectionPath(unknown));
            setText(search, "8080");
            TreePath match = treeItem(tree, "8080 CPU");
            assertTrue(onEdt(() -> render(tree, match).isEnabled()));
            runOnEdt(() -> tree.setSelectionPath(match));
            click(dialog, 365, 240);

            assertTrue(schema.getConnectionLines().isEmpty());
            triggerButton(findButton(dialog, "Apply connection"));
            Element cpu = schema.getAllElements().stream().filter(e -> e.getPluginType() == PLUGIN_TYPE.CPU)
                    .findFirst().orElseThrow();
            assertTrue(schema.allowsLookup(dcdd.getPluginId(), cpu.getPluginId()));
            assertFalse(schema.allowsLookup(cpu.getPluginId(), dcdd.getPluginId()));
            var connections = connectionsTable(dialog);
            runOnEdt(() -> {
                assertEquals(List.of("From", "To", "Both?", "From port", "To port", "Actions"),
                        java.util.stream.IntStream.range(0, connections.getColumnCount())
                                .mapToObj(connections::getColumnName).collect(java.util.stream.Collectors.toList()));
                assertEquals("MITS 88-DCDD", connections.getValueAt(0, 0));
                assertEquals("8080 CPU", connections.getValueAt(0, 1));
                assertEquals(Boolean.FALSE, connections.getValueAt(0, 2));
                var button = (JButton) connections.prepareRenderer(connections.getCellRenderer(0, 5), 0, 5);
                assertNotNull(button.getIcon());
                assertTrue(button.getText() == null || button.getText().isEmpty());
                assertEquals("Delete this connection", button.getToolTipText());
            });
            findComponent(dialog, JTextArea.class,
                    text -> text.getText().equals("Context8080 (first accessible) → 8080 CPU"));
            clickCell(connections, 0, 2);
            assertTrue(onEdt(() -> schema.allowsLookup(cpu.getPluginId(), dcdd.getPluginId())));

            clickCell(connectionsTable(dialog), 0, 5);
            findLabel(dialog, "⚠ Missing connection");
            triggerButton(findButton(dialog, "Preview connection"));
            assertTrue(schema.getConnectionLines().isEmpty());
            triggerButton(findButton(dialog, "Apply connection"));
            findComponent(dialog, JTextArea.class,
                    text -> text.getText().equals("Context8080 (first accessible) → 8080 CPU"));
        }
    }

    @Test
    public void previewsAndConnectsTheSelectedPortOfAMultiPortProvider() throws Exception {
        String classPath = "dependencies/APluginDependsOnB.class";
        File classFile = new File(getClass().getClassLoader().getResource(classPath).toURI());
        File jar = temporary.newFile("multi-port-tape.jar");
        String tapeContext = "net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext";
        new JarCreator().createJar(jar, classPath, classFile, String.join("\n",
                "pluginClass = \"dependencies.APluginDependsOnB\"", "type = \"device\"", "title = \"Tape bank\"",
                "[[provides]]", "interface = \"" + tapeContext + "\"", "port = \"first\"",
                "[[provides]]", "interface = \"" + tapeContext + "\"", "port = \"second\""), "device:abstract-tape");
        try (ComputerConfig config = createComputer("Multi-port tape wiring")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "RASP CPU", "rasp-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("tape", jar.getAbsolutePath(), Config.inMemory())));
            SchemaEditorDialog dialog = openEditor(config);
            Element cpu = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("cpu")).findFirst().orElseThrow();

            select(dialog, cpu);
            var choices = findComponent(dialog, JComboBox.class,
                    box -> "Provider for Input tape".equals(box.getAccessibleContext().getAccessibleName()));
            runOnEdt(() -> {
                assertEquals(2, choices.getItemCount());
                assertEquals("Tape bank · first", choices.getItemAt(0));
                assertEquals("Tape bank · second", choices.getItemAt(1));
                choices.setSelectedIndex(1);
            });
            triggerButton(findButton(dialog, "Preview connection"));
            findComponent(dialog, JTextArea.class, text -> text.getText().equals("Preview RASP CPU → Tape bank · second"));
            triggerButton(findButton(dialog, "Apply connection"));

            var connections = onEdt(() -> dialog.getSchema().getConnections());
            assertEquals(1, connections.size());
            assertEquals("input", connections.get(0).getFromPort());
            assertEquals("second", connections.get(0).getToPort());
        }
    }

    @Test
    public void previewKeepsAnInvalidPortEditOpenAndCommitsItAfterCorrection() throws Exception {
        try (ComputerConfig config = createComputer("Editing before a connection preview")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "RASP CPU", "rasp-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("tape", "abstract-tape.jar", Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));
            SchemaEditorDialog dialog = openEditor(config);
            Schema schema = dialog.getSchema();
            Element cpu = schema.getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("cpu")).findFirst().orElseThrow();
            select(dialog, cpu);
            var table = connectionsTable(dialog);
            var preview = findButton(dialog, "Preview connection");
            runOnEdt(() -> {
                assertTrue(table.editCellAt(0, table.getColumnModel().getColumnIndex("From port")));
                ((JTextField) table.getEditorComponent()).setText("Invalid port");
            });

            triggerButton(preview);

            assertSame(table, connectionsTable(dialog));
            assertTrue(onEdt(table::isEditing));
            assertEquals("input", onEdt(() -> schema.getConnectionLines().get(0).fromPort()));

            runOnEdt(() -> ((JTextField) table.getEditorComponent()).setText("spare"));

            triggerButton(preview);

            assertEquals("spare", onEdt(() -> schema.getConnectionLines().get(0).fromPort()));
            assertEquals(1, onEdt(() -> schema.getConnectionLines().size()).intValue());
            triggerButton(findButton(dialog, "Apply connection"));
            assertEquals(List.of("spare", "output"), onEdt(() -> schema.getConnections().stream()
                    .map(PluginConnection::getFromPort).collect(java.util.stream.Collectors.toList())));
        }
    }

    @Test
    public void editsBothConnectionPortsAndSavesThem() throws Exception {
        try (ComputerConfig config = createComputer("Named tape wiring")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "RASP CPU", "rasp-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("tape", "abstract-tape.jar", Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));
            SchemaEditorDialog dialog = openEditor(config);
            Element cpu = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("cpu")).findFirst().orElseThrow();
            select(dialog, cpu);

            var table = connectionsTable(dialog);
            runOnEdt(() -> {
                assertTrue(table.editCellAt(0, table.getColumnModel().getColumnIndex("From port")));
                ((JTextField) table.getEditorComponent()).setText("output");
                assertTrue(table.getCellEditor().stopCellEditing());
            });
            var refreshed = connectionsTable(dialog);
            runOnEdt(() -> {
                assertTrue(refreshed.editCellAt(0, refreshed.getColumnModel().getColumnIndex("To port")));
                ((JTextField) refreshed.getEditorComponent()).setText("missing");
                assertTrue(refreshed.getCellEditor().stopCellEditing());
            });

            findComponent(dialog, JTextArea.class, text -> text.getText().contains("on port missing"));
            triggerButton(findButton(dialog, "Save & Close"));
            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                PluginConnection connection = reopened.getConnections().get(0);
                assertEquals("output", connection.getFromPort());
                assertEquals("missing", connection.getToPort());
            }
        }
    }

    @Test
    public void canvasCommitsValidPortEditsAndKeepsInvalidEditsOpen() throws Exception {
        try (ComputerConfig config = createComputer("Editing tape ports")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "RASP CPU", "rasp-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("tape", "abstract-tape.jar", Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));
            SchemaEditorDialog dialog = openEditor(config);
            Element cpu = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("cpu")).findFirst().orElseThrow();
            Element tape = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("tape")).findFirst().orElseThrow();
            select(dialog, cpu);
            var table = connectionsTable(dialog);
            runOnEdt(() -> {
                assertTrue(table.editCellAt(0, table.getColumnModel().getColumnIndex("From port")));
                ((JTextField) table.getEditorComponent()).setText("Invalid port");
            });

            select(dialog, tape);

            assertTrue(onEdt(table::isEditing));
            assertEquals("input", onEdt(() -> dialog.getSchema().getConnectionLines().get(0).fromPort()));

            runOnEdt(() -> ((JTextField) table.getEditorComponent()).setText("output"));
            select(dialog, tape);

            assertFalse(onEdt(table::isEditing));
            assertEquals("output", onEdt(() -> dialog.getSchema().getConnectionLines().get(0).fromPort()));
        }
    }

    @Test
    public void manuallyWiresAndSavesAWrongProviderWithWarnings() throws Exception {
        try (ComputerConfig config = createComputer("Incompatible wiring")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "SSEM CPU", "ssem-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory()),
                    PluginConfig.create("pio", PLUGIN_TYPE.DEVICE, "PIO", "88-pio.jar",
                            SchemaPoint.of(150, 415), Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("pio", "dcdd", false, List.of())));
            SchemaEditorDialog dialog = openEditor(config);
            Element consumer = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("dcdd")).findFirst().orElseThrow();
            Element wrongProvider = dialog.getSchema().getAllElements().stream()
                    .filter(element -> element.getPluginId().equals("cpu")).findFirst().orElseThrow();
            triggerButton(findComponent(dialog, JToggleButton.class, button -> "Wire".equals(button.getText())));
            select(dialog, consumer);
            select(dialog, wrongProvider);
            select(dialog, consumer);
            findLabel(dialog, "⚠ Missing connection");
            var connections = connectionsTable(dialog);
            runOnEdt(() -> {
                assertEquals(2, connections.getRowCount());
                assertEquals("SSEM CPU", connections.getValueAt(1, 1));
                connections.setRowSelectionInterval(1, 1);
            });
            var report = findComponent(dialog, JTextArea.class, text -> text.getText().contains("does not register"));
            runOnEdt(() -> {
                connections.setRowSelectionInterval(0, 0);
                assertFalse(SwingUtilities.isDescendingFrom(report, dialog));
            });
            triggerButton(findButton(dialog, "Save & Close"));
            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                var connection = reopened.getConnections().stream()
                        .filter(line -> "dcdd".equals(line.getFromPluginId())).findFirst().orElseThrow();
                assertEquals("cpu", connection.getToPluginId());
            }
        }
    }

    @Test
    public void settingsStayStagedAndSaveScalarListNestedAndUndeclaredValues() throws Exception {
        Path jar = settingsFixture();
        try (ComputerConfig config = createComputer("Settings")) {
            Config stored = new TomlParser().parse("scalar = 3\npalette = [1, 2]\nlegacy = \"kept\"\nmode = \"legacy-mode\"\n"
                    + "[options]\ncount = 9\nunchanged = true\nlegacyNested = 42\n");
            config.setDevices(List.of(device("settings", jar.toString(), stored)));
            byte[] before = Files.readAllBytes(config.getPath());

            SchemaEditorDialog dialog = openEditor(config);
            Element instance = dialog.getSchema().getAllElements().get(0);
            select(dialog, instance);
            DrawingPanel canvas = findComponent(dialog, DrawingPanel.class, panel -> true);
            JTable table = findComponent(dialog, JTable.class, widget -> "schemaSettings".equals(widget.getName()));
            assertFalse(onEdt(() -> table.isCellEditable(row(table, "legacy (read-only)"), 1)));
            runOnEdt(() -> {
                assertTrue(table.editCellAt(row(table, "Scalar"), 1));
                JTextField field = (JTextField) table.getEditorComponent();
                field.setText("invalid integer");
                assertFalse(table.getCellEditor().stopCellEditing());
                int x = instance.getX();
                int y = instance.getY();
                int border = x + instance.getWidth() / 2;
                canvas.mouseMoved(mouse(canvas, MouseEvent.MOUSE_MOVED, MouseEvent.NOBUTTON, border, y));
                canvas.mousePressed(mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, border, y));
                canvas.mouseDragged(mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, x + 120, y + 100));
                canvas.mouseReleased(mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, x + 120, y + 100));
                assertEquals(x, instance.getX());
                assertEquals(y, instance.getY());
                field.setText("27");
                assertTrue(table.getCellEditor().stopCellEditing());
                assertTrue(table.editCellAt(row(table, "Mode"), 1));
                assertEquals("legacy-mode", ((JComboBox<?>) table.getEditorComponent()).getSelectedItem());
                assertTrue(table.getCellEditor().stopCellEditing());
            });

            JButton add = findButton(dialog, "Add setting…");
            SwingUtilities.invokeLater(() -> add.doClick(0));
            var addDialog = waitForWindow(JDialog.class, window -> "Add setting".equals(window.getTitle()));
            var choice = findComponent(addDialog, JOptionPane.class, pane -> true);
            runOnEdt(() -> {
                assertEquals(List.of("Declared flag (flag)"),
                        Arrays.stream(choice.getSelectionValues()).map(Object::toString).collect(java.util.stream.Collectors.toList()));
                choice.setInputValue(choice.getSelectionValues()[0]);
                choice.setValue(JOptionPane.OK_OPTION);
            });
            waitUntil(() -> rowOrMissing(table, "Declared flag") >= 0);

            editToml(dialog, table, "Palette", "value = [2, 7, 1]");
            editToml(dialog, table, "Options", "[value]\ncount = 18");
            assertArrayEquals(before, Files.readAllBytes(config.getPath()));

            triggerButton(findButton(dialog, "Save & Close"));
            assertFalse(onEdt(dialog::isDisplayable));
            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                Config actual = reopened.getDevices().get(0).getPluginSettings();
                assertEquals(27, actual.getInt("scalar"));
                assertEquals(List.of(2, 7, 1), actual.<List<Integer>>get("palette"));
                assertEquals(18, actual.getInt("options.count"));
                assertEquals(true, actual.get("options.unchanged"));
                assertEquals(42, actual.getInt("options.legacyNested"));
                assertEquals("kept", actual.get("legacy"));
                assertEquals("legacy-mode", actual.get("mode"));
                assertEquals(true, actual.get("flag"));
            }
        }
    }

    @Test
    public void removesDeclaredSettingOnSaveAndPreservesReadOnlySettings() throws Exception {
        Path jar = settingsFixture();
        try (ComputerConfig config = createComputer("Remove setting")) {
            Config stored = new TomlParser().parse("flag = false\nlegacy = \"kept\"\n");
            config.setDevices(List.of(device("settings", jar.toString(), stored)));
            byte[] before = Files.readAllBytes(config.getPath());

            SchemaEditorDialog dialog = openEditor(config);
            select(dialog, dialog.getSchema().getAllElements().get(0));
            JTable table = findComponent(dialog, JTable.class, widget -> "schemaSettings".equals(widget.getName()));
            JButton remove = findButton(dialog, "Remove");
            runOnEdt(() -> {
                assertFalse(remove.isEnabled());
                int legacy = row(table, "legacy (read-only)");
                table.setRowSelectionInterval(legacy, legacy);
                assertFalse(remove.isEnabled());

                int flag = row(table, "Declared flag");
                table.setRowSelectionInterval(flag, flag);
                assertTrue(remove.isEnabled());
                remove.doClick(0);
                assertEquals(-1, rowOrMissing(table, "Declared flag"));
                assertFalse(remove.isEnabled());
            });
            assertArrayEquals(before, Files.readAllBytes(config.getPath()));

            triggerButton(findButton(dialog, "Save & Close"));
            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                Config actual = reopened.getDevices().get(0).getPluginSettings();
                assertFalse(actual.contains("flag"));
                assertEquals("kept", actual.get("legacy"));
            }
        }
    }

    @Test
    public void placingACpuReplacesAnUnavailableCpuAndKeepsItsSettingsAndConnections() throws Exception {
        try (ComputerConfig config = createComputer("Unavailable CPU")) {
            Config settings = Config.inMemory();
            settings.set("oldValue", List.of(1, 2, 3));
            String root = "dependencies/APluginDependsOnB.class";
            File classFile = new File(getClass().getClassLoader().getResource(root).toURI());
            File unavailable = temporary.newFile("legacy-plugin.jar");
            new JarCreator().createJar(unavailable, root, classFile, null);
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "Legacy CPU", unavailable.toString(),
                    SchemaPoint.of(460, 315), settings));
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("dcdd", "cpu", false, List.of())));
            SchemaEditorDialog dialog = openEditor(config);
            Element missing = dialog.getSchema().getAllElements().get(0);
            select(dialog, missing);
            findLabel(dialog, "Plugin unavailable");
            findComponent(dialog, JTextArea.class,
                    text -> text.getText().contains("Missing META-INF/emustudio/plugin.toml"));
            assertEquals("Plugin unavailable", missing.displayTitle());
            setText(findComponent(dialog, JTextField.class, field -> "schemaPluginSearch".equals(field.getName())), "8080");
            JTree tree = findComponent(dialog, JTree.class, view -> "schemaPluginLibrary".equals(view.getName()));
            TreePath replacement = treeItem(tree, "8080 CPU");
            runOnEdt(() -> tree.setSelectionPath(replacement));
            click(dialog, 300, 240);
            triggerButton(findButton(dialog, "Save & Close"));

            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                PluginConfig cpu = reopened.getCPU().orElseThrow();
                assertEquals("cpu", cpu.getPluginId());
                assertEquals("8080-cpu.jar", cpu.getPluginFile());
                assertEquals(List.of(1, 2, 3), cpu.getPluginSettings().get("oldValue"));
                assertEquals("cpu", reopened.getConnections().get(0).getToPluginId());
            }
        }
    }

    private ComputerConfig createComputer(String name) throws Exception {
        return ComputerConfig.create(name, temporary.getRoot().toPath().resolve("computer.toml"));
    }

    private JTable connectionsTable(SchemaEditorDialog editor) {
        return findComponent(editor, JTable.class, table -> "schemaConnections".equals(table.getName()));
    }

    private void clickCell(JTable table, int row, int column) {
        runOnEdt(() -> {
            var bounds = table.getCellRect(row, column, true);
            int x = bounds.x + bounds.width / 2;
            int y = bounds.y + bounds.height / 2;
            table.dispatchEvent(mouse(table, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, x, y));
            table.dispatchEvent(mouse(table, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, x, y));
        });
    }

    private PluginConfig device(String id, String path, Config settings) {
        return PluginConfig.create(id, PLUGIN_TYPE.DEVICE, id, path, SchemaPoint.of(155, 140), settings);
    }

    private Path settingsFixture() throws Exception {
        String root = "dependencies/APluginDependsOnB.class";
        File classFile = new File(getClass().getClassLoader().getResource(root).toURI());
        File plugin = temporary.newFile("settings-fixture.jar");
        new JarCreator().createJar(plugin, root, classFile, String.join("\n",
                "pluginClass = \"dependencies.APluginDependsOnB\"",
                "type = \"device\"",
                "title = \"Settings fixture\"",
                "provides = []",
                "requires = []",
                "[settings]",
                "scalar = {label = \"Scalar\", type = \"integer\"}",
                "flag = {label = \"Declared flag\", type = \"boolean\", default = true}",
                "mode = {label = \"Mode\", type = \"string\", choices = [\"first\", \"second\"]}",
                "palette = {label = \"Palette\", type = \"list\", items = {type = \"integer\"}}",
                "[settings.options]",
                "label = \"Options\"",
                "type = \"table\"",
                "[settings.options.keys]",
                "count = {label = \"Count\", type = \"integer\"}",
                "unchanged = {label = \"Unchanged\", type = \"boolean\"}"));
        return plugin.toPath();
    }

    private SchemaEditorDialog openEditor(ComputerConfig config) throws InterruptedException {
        var dialog = onEdt(() -> new SchemaEditorDialog(new JDialog(),
                new Schema(config, new AppSettings(Config.inMemory(), false)), mock(Dialogs.class), new EmuStudioGui()));
        showDialog(dialog);
        runOnEdt(() -> {
            dialog.setModal(false);
            dialog.setVisible(true);
        });
        JTree tree = findComponent(dialog, JTree.class, view -> "schemaPluginLibrary".equals(view.getName()));
        waitUntil(() -> tree.getRowCount() > 0);
        return dialog;
    }

    private void select(SchemaEditorDialog dialog, Element element) {
        click(dialog, element.getX(), element.getY());
    }

    private void click(SchemaEditorDialog dialog, int x, int y) {
        DrawingPanel canvas = findComponent(dialog, DrawingPanel.class, panel -> true);
        runOnEdt(() -> {
            canvas.setZoom(1);
            var image = new BufferedImage(600, 500, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            try {
                canvas.paintComponent(graphics);
            } finally {
                graphics.dispose();
            }
            canvas.mousePressed(mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, x, y));
            canvas.mouseReleased(mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, x, y));
        });
    }

    private static MouseEvent mouse(Component source, int id, int button, int x, int y) {
        int modifiers = id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0;
        return new MouseEvent(source, id, System.currentTimeMillis(), modifiers, x, y, 1, false, button);
    }

    private TreePath treeItem(JTree tree, String title) {
        return onEdt(() -> {
            for (int row = 0; row < tree.getRowCount(); row++) {
                TreePath path = tree.getPathForRow(row);
                Component view = render(tree, path);
                if (view instanceof JLabel && ((JLabel) view).getText().contains("<b>" + title + "</b>")) {
                    return path;
                }
            }
            throw new AssertionError("Could not find library row " + title);
        });
    }

    private Component render(JTree tree, TreePath path) {
        return tree.getCellRenderer().getTreeCellRendererComponent(tree, path.getLastPathComponent(),
                false, false, true, tree.getRowForPath(path), false);
    }

    private void editToml(SchemaEditorDialog editor, JTable table, String label, String source) throws InterruptedException {
        runOnEdt(() -> {
            int row = row(table, label);
            table.setRowSelectionInterval(row, row);
        });
        JButton edit = findButton(editor, "Edit…");
        SwingUtilities.invokeLater(() -> edit.doClick(0));
        JDialog valueDialog = waitForWindow(JDialog.class, window -> label.equals(window.getTitle()));
        JTextArea input = findComponent(valueDialog, JTextArea.class, area -> "schemaTomlValue".equals(area.getName()));
        var pane = findComponent(valueDialog, JOptionPane.class, widget -> true);
        runOnEdt(() -> {
            input.setText(source);
            pane.setValue(JOptionPane.OK_OPTION);
        });
        waitUntil(() -> !valueDialog.isShowing());
    }

    private static int row(JTable table, String label) {
        int row = rowOrMissing(table, label);
        if (row < 0) {
            throw new AssertionError("Could not find settings row " + label);
        }
        return row;
    }

    private static int rowOrMissing(JTable table, String label) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (label.equals(table.getValueAt(row, 0))) {
                return row;
            }
        }
        return -1;
    }

    private void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < end) {
            if (onEdt(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(25);
        }
        fail("The editor did not reach the expected state");
    }
}
