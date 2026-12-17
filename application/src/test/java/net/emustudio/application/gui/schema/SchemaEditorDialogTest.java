/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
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
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
    public void detailsScrollWhenNarrowCollapseAndRestoreTheirWidth() throws Exception {
        try (ComputerConfig config = createComputer("Terminal settings")) {
            Config settings = Config.inMemory();
            settings.set("inputFileName", "");
            config.setDevices(List.of(device("terminal", "vt100-terminal.jar", settings)));
            SchemaEditorDialog dialog = openEditor(config);
            select(dialog, dialog.getSchema().getAllElements().get(0));
            JScrollPane details = findComponent(dialog, JScrollPane.class, pane -> "schemaDetails".equals(pane.getName()));
            JButton toggle = findComponent(dialog, JButton.class, button -> "Collapse details".equals(button.getToolTipText()));
            JButton browse = findComponent(dialog, JButton.class, button -> "schemaBrowseFile".equals(button.getName()));
            JSplitPane split = onEdt(() -> (JSplitPane) SwingUtilities.getAncestorOfClass(JSplitPane.class, details));
            JScrollBar horizontal = onEdt(details::getHorizontalScrollBar);

            runOnEdt(() -> {
                split.setDividerLocation(split.getMaximumDividerLocation() - 100);
                dialog.validate();
                horizontal.setValue(horizontal.getMaximum());
            });

            int narrowWidth = onEdt(details::getWidth);
            int browseRight = onEdt(() -> SwingUtilities.convertPoint(browse, browse.getWidth(), 0, details.getViewport()).x);
            assertTrue(onEdt(horizontal::isVisible));
            assertTrue(onEdt(browse::isShowing));
            assertTrue(browseRight > 0 && browseRight <= onEdt(() -> details.getViewport().getWidth()));

            runOnEdt(() -> {
                split.setDividerLocation(split.getMinimumDividerLocation());
                dialog.validate();
            });

            int wideWidth = onEdt(details::getWidth);
            int wideParentWidth = onEdt(() -> details.getParent().getWidth());
            assertTrue(wideWidth > narrowWidth);
            assertFalse(onEdt(horizontal::isVisible));

            triggerButton(toggle);
            runOnEdt(dialog::validate);

            assertFalse(onEdt(details::isVisible));
            assertTrue(onEdt(toggle::isShowing));
            assertTrue(onEdt(() -> details.getParent().getWidth()) < wideParentWidth);
            assertEquals("Expand details", onEdt(() -> toggle.getAccessibleContext().getAccessibleName()));

            triggerButton(toggle);

            assertTrue(onEdt(details::isVisible));
            assertEquals(wideWidth, onEdt(details::getWidth).intValue());
        }
    }

    @Test
    public void fitShrinksAZoomedInCanvas() throws Exception {
        try (ComputerConfig config = createComputer("Zoom")) {
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory())));
            SchemaEditorDialog dialog = openEditor(config);
            DrawingPanel canvas = findComponent(dialog, DrawingPanel.class, panel -> true);
            triggerButton(findButton(dialog, "+"));
            double enlarged = onEdt(canvas::zoom);

            triggerButton(findButton(dialog, "Fit"));

            assertTrue(onEdt(canvas::zoom) < enlarged);
        }
    }

    @Test
    public void libraryRanksProvidersByCompatibilityAndAppliesTheChosenConnection() throws Exception {
        try (ComputerConfig config = createComputer("Altair wiring")) {
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory())));
            SchemaEditorDialog dialog = openEditor(config);
            Schema schema = dialog.getSchema();
            Element dcdd = schema.getAllElements().get(0);
            JTextField search = findComponent(dialog, JTextField.class, field -> "schemaPluginSearch".equals(field.getName()));
            JTree tree = findComponent(dialog, JTree.class, view -> "schemaPluginLibrary".equals(view.getName()));
            JButton pluginsToggle = findComponent(dialog, JButton.class,
                    button -> "Collapse plugins".equals(button.getToolTipText()));
            String report = "Context8080 (first accessible) → 8080 CPU";

            // Looking for a provider reopens collapsed plugins
            triggerButton(pluginsToggle);

            assertFalse(onEdt(search::isShowing));
            assertEquals("Expand plugins", onEdt(pluginsToggle::getToolTipText));

            select(dialog, dcdd);
            findLabel(dialog, "⚠ Missing connection");
            triggerButton(findButton(dialog, "Find provider…"));

            assertTrue(onEdt(search::isShowing));
            assertEquals("Collapse plugins", onEdt(pluginsToggle::getToolTipText));

            // A context mismatch is disabled and cannot be placed
            setText(search, "ssem cpu");
            TreePath mismatch = treeItem(tree, "SSEM CPU");
            runOnEdt(() -> tree.setSelectionPath(mismatch));
            click(dialog, 300, 240);

            assertFalse(onEdt(() -> render(tree, mismatch).isEnabled()));
            assertTrue(rowText(tree, mismatch).contains("Context mismatch"));
            assertEquals(1, schema.getAllElements().size());

            // Unverified providers stay selectable; a match is placed without wiring yet
            select(dialog, dcdd);
            triggerButton(findButton(dialog, "Find provider…"));
            setText(search, "88-4pio");
            TreePath unverified = treeItem(tree, "88-PIO/4PIO");
            runOnEdt(() -> tree.setSelectionPath(unverified));
            setText(search, "8080");
            TreePath match = treeItem(tree, "8080 CPU");
            runOnEdt(() -> tree.setSelectionPath(match));
            click(dialog, 365, 240);

            assertTrue(onEdt(() -> render(tree, unverified).isEnabled()));
            assertTrue(rowText(tree, unverified).contains("Unverified"));
            assertTrue(onEdt(() -> render(tree, match).isEnabled()));
            assertTrue(schema.getConnectionLines().isEmpty());

            // Apply wires the consumer to the placed provider one way
            triggerButton(findButton(dialog, "Apply connection"));

            Element cpu = schema.getAllElements().stream().filter(e -> e.getPluginType() == PLUGIN_TYPE.CPU)
                    .findFirst().orElseThrow();
            JTable connections = connectionsTable(dialog);
            assertTrue(schema.allowsLookup(dcdd.getPluginId(), cpu.getPluginId()));
            assertFalse(schema.allowsLookup(cpu.getPluginId(), dcdd.getPluginId()));
            assertEquals(List.of("From", "To", "Both?", "From port", "To port", "Actions"), onEdt(() -> IntStream
                    .range(0, connections.getColumnCount()).mapToObj(connections::getColumnName).collect(Collectors.toList())));
            assertEquals(List.of("MITS 88-DCDD", "8080 CPU", false), onEdt(() -> List.of(
                    connections.getValueAt(0, 0), connections.getValueAt(0, 1), connections.getValueAt(0, 2))));
            assertEquals("Delete this connection", onEdt(() ->
                    ((JButton) connections.prepareRenderer(connections.getCellRenderer(0, 5), 0, 5)).getToolTipText()));
            findComponent(dialog, JTextArea.class, text -> text.getText().equals(report));

            // Both? opens the reverse lookup
            clickCell(connections, 0, 2);

            assertTrue(onEdt(() -> schema.allowsLookup(cpu.getPluginId(), dcdd.getPluginId())));

            // After deleting, preview does not wire but apply does
            clickCell(connectionsTable(dialog), 0, 5);
            findLabel(dialog, "⚠ Missing connection");
            triggerButton(findButton(dialog, "Preview connection"));

            assertTrue(schema.getConnectionLines().isEmpty());

            triggerButton(findButton(dialog, "Apply connection"));

            findComponent(dialog, JTextArea.class, text -> text.getText().equals(report));
        }
    }

    @Test
    public void previewsAndConnectsTheSelectedPortOfAMultiPortProvider() throws Exception {
        String tapeContext = "net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext";
        File jar = pluginJar("multi-port-tape.jar", String.join("\n",
                "pluginClass = \"dependencies.APluginDependsOnB\"", "type = \"device\"", "title = \"Tape bank\"",
                "[[provides]]", "interface = \"" + tapeContext + "\"", "port = \"first\"",
                "[[provides]]", "interface = \"" + tapeContext + "\"", "port = \"second\""), "device:abstract-tape");
        try (ComputerConfig config = createComputer("Multi-port tape wiring")) {
            config.setCPU(raspCpu());
            config.setDevices(List.of(device("tape", jar.getAbsolutePath(), Config.inMemory())));
            SchemaEditorDialog dialog = openEditor(config);
            select(dialog, element(dialog, "cpu"));
            JComboBox<?> choices = findComponent(dialog, JComboBox.class,
                    box -> "Provider for Input tape".equals(box.getAccessibleContext().getAccessibleName()));
            List<Object> offered = onEdt(() -> List.of(choices.getItemAt(0), choices.getItemAt(1)));
            int offeredCount = onEdt(choices::getItemCount);

            runOnEdt(() -> choices.setSelectedIndex(1));
            triggerButton(findButton(dialog, "Preview connection"));
            findComponent(dialog, JTextArea.class, text -> text.getText().equals("Preview RASP CPU → Tape bank · second"));
            triggerButton(findButton(dialog, "Apply connection"));

            List<PluginConnection> connections = onEdt(() -> dialog.getSchema().getConnections());
            assertEquals(2, offeredCount);
            assertEquals(List.of("Tape bank · first", "Tape bank · second"), offered);
            assertEquals(1, connections.size());
            assertEquals("input", connections.get(0).getFromPort());
            assertEquals("second", connections.get(0).getToPort());
        }
    }

    @Test
    public void previewKeepsAnInvalidPortEditOpenAndCommitsItAfterCorrection() throws Exception {
        try (ComputerConfig config = tapeComputer("Editing before a connection preview")) {
            SchemaEditorDialog dialog = openEditor(config);
            Schema schema = dialog.getSchema();
            select(dialog, element(dialog, "cpu"));
            JTable table = connectionsTable(dialog);
            JButton preview = findButton(dialog, "Preview connection");
            editCell(table, "From port", "Invalid port");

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
                    .map(PluginConnection::getFromPort).collect(Collectors.toList())));
        }
    }

    @Test
    public void portEditsCommitWhenValidOnCanvasSelectionOrStopAndAreSaved() throws Exception {
        try (ComputerConfig config = tapeComputer("Editing tape ports")) {
            SchemaEditorDialog dialog = openEditor(config);
            Element cpu = element(dialog, "cpu");
            Element tape = element(dialog, "tape");
            select(dialog, cpu);
            JTable table = connectionsTable(dialog);

            // Selecting another element keeps an invalid edit open
            editCell(table, "From port", "Invalid port");
            select(dialog, tape);

            assertTrue(onEdt(table::isEditing));
            assertEquals("input", onEdt(() -> dialog.getSchema().getConnectionLines().get(0).fromPort()));

            // ...and commits a valid one
            runOnEdt(() -> ((JTextField) table.getEditorComponent()).setText("output"));
            select(dialog, tape);

            assertFalse(onEdt(table::isEditing));
            assertEquals("output", onEdt(() -> dialog.getSchema().getConnectionLines().get(0).fromPort()));

            // An unknown target port is accepted with a warning and saved
            select(dialog, cpu);
            JTable refreshed = connectionsTable(dialog);
            editCell(refreshed, "To port", "missing");
            assertTrue(onEdt(() -> refreshed.getCellEditor().stopCellEditing()));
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
    public void manuallyWiresAndSavesAWrongProviderWithWarnings() throws Exception {
        try (ComputerConfig config = createComputer("Incompatible wiring")) {
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "SSEM CPU", "ssem-cpu.jar",
                    SchemaPoint.of(380, 240), Config.inMemory()));
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory()),
                    PluginConfig.create("pio", PLUGIN_TYPE.DEVICE, "PIO", "88-pio.jar", SchemaPoint.of(150, 415), Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("pio", "dcdd", false, List.of())));
            SchemaEditorDialog dialog = openEditor(config);
            Element consumer = element(dialog, "dcdd");

            triggerButton(findComponent(dialog, JToggleButton.class, button -> "Wire".equals(button.getText())));
            select(dialog, consumer);
            select(dialog, element(dialog, "cpu"));
            select(dialog, consumer);

            findLabel(dialog, "⚠ Missing connection");
            JTable connections = connectionsTable(dialog);
            assertEquals(2, onEdt(connections::getRowCount).intValue());
            assertEquals("SSEM CPU", onEdt(() -> connections.getValueAt(1, 1)));

            runOnEdt(() -> connections.setRowSelectionInterval(1, 1));
            JTextArea report = findComponent(dialog, JTextArea.class, text -> text.getText().contains("does not register"));
            runOnEdt(() -> connections.setRowSelectionInterval(0, 0));

            assertFalse(onEdt(() -> SwingUtilities.isDescendingFrom(report, dialog)));

            triggerButton(findButton(dialog, "Save & Close"));

            try (ComputerConfig reopened = ComputerConfig.load(config.getPath())) {
                PluginConnection connection = reopened.getConnections().stream()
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

            // An invalid value blocks dragging until it is fixed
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

            // Only undeclared-but-declared settings are offered for adding
            JButton add = findButton(dialog, "Add setting…");
            SwingUtilities.invokeLater(() -> add.doClick(0));
            JOptionPane choice = findComponent(waitForWindow(JDialog.class, window -> "Add setting".equals(window.getTitle())),
                    JOptionPane.class, pane -> true);
            assertEquals(List.of("Declared flag (flag)"), onEdt(() -> Arrays.stream(choice.getSelectionValues())
                    .map(Object::toString).collect(Collectors.toList())));
            runOnEdt(() -> {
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
            config.setDevices(List.of(device("settings", jar.toString(), new TomlParser().parse("flag = false\nlegacy = \"kept\"\n"))));
            byte[] before = Files.readAllBytes(config.getPath());
            SchemaEditorDialog dialog = openEditor(config);
            select(dialog, dialog.getSchema().getAllElements().get(0));
            JTable table = findComponent(dialog, JTable.class, widget -> "schemaSettings".equals(widget.getName()));
            JButton remove = findButton(dialog, "Remove");

            assertFalse(onEdt(remove::isEnabled));

            runOnEdt(() -> selectRow(table, "legacy (read-only)"));

            assertFalse(onEdt(remove::isEnabled));

            runOnEdt(() -> selectRow(table, "Declared flag"));

            assertTrue(onEdt(remove::isEnabled));

            triggerButton(remove);

            assertEquals(-1, onEdt(() -> rowOrMissing(table, "Declared flag")).intValue());
            assertFalse(onEdt(remove::isEnabled));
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
        File unavailable = pluginJar("legacy-plugin.jar", null);
        try (ComputerConfig config = createComputer("Unavailable CPU")) {
            Config settings = Config.inMemory();
            settings.set("oldValue", List.of(1, 2, 3));
            config.setCPU(PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "Legacy CPU", unavailable.toString(),
                    SchemaPoint.of(460, 315), settings));
            config.setDevices(List.of(device("dcdd", "88-dcdd.jar", Config.inMemory())));
            config.setConnections(List.of(PluginConnection.create("dcdd", "cpu", false, List.of())));
            SchemaEditorDialog dialog = openEditor(config);
            Element missing = dialog.getSchema().getAllElements().get(0);
            select(dialog, missing);

            findLabel(dialog, "Plugin unavailable");
            findComponent(dialog, JTextArea.class, text -> text.getText().contains("Missing META-INF/emustudio/plugin.toml"));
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

    private ComputerConfig tapeComputer(String name) throws Exception {
        ComputerConfig config = createComputer(name);
        config.setCPU(raspCpu());
        config.setDevices(List.of(device("tape", "abstract-tape.jar", Config.inMemory())));
        config.setConnections(List.of(PluginConnection.create("cpu", "tape", false, List.of(), "input", "default")));
        return config;
    }

    private static PluginConfig raspCpu() {
        return PluginConfig.create("cpu", PLUGIN_TYPE.CPU, "RASP CPU", "rasp-cpu.jar", SchemaPoint.of(380, 240), Config.inMemory());
    }

    private static Element element(SchemaEditorDialog dialog, String pluginId) {
        return dialog.getSchema().getAllElements().stream()
                .filter(element -> element.getPluginId().equals(pluginId)).findFirst().orElseThrow();
    }

    private File pluginJar(String fileName, String descriptor, String... dependencies) throws Exception {
        String root = "dependencies/APluginDependsOnB.class";
        File classFile = new File(getClass().getClassLoader().getResource(root).toURI());
        File jar = temporary.newFile(fileName);
        new JarCreator().createJar(jar, root, classFile, descriptor, dependencies);
        return jar;
    }

    private void editCell(JTable table, String column, String text) {
        runOnEdt(() -> {
            assertTrue(table.editCellAt(0, table.getColumnModel().getColumnIndex(column)));
            ((JTextField) table.getEditorComponent()).setText(text);
        });
    }

    private static void selectRow(JTable table, String label) {
        int row = row(table, label);
        table.setRowSelectionInterval(row, row);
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
        return pluginJar("settings-fixture.jar", String.join("\n",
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
                "unchanged = {label = \"Unchanged\", type = \"boolean\"}")).toPath();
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

    private String rowText(JTree tree, TreePath path) {
        return onEdt(() -> ((JLabel) render(tree, path)).getText());
    }

    private Component render(JTree tree, TreePath path) {
        return tree.getCellRenderer().getTreeCellRendererComponent(tree, path.getLastPathComponent(),
                false, false, true, tree.getRowForPath(path), false);
    }

    private void editToml(SchemaEditorDialog editor, JTable table, String label, String source) throws InterruptedException {
        runOnEdt(() -> selectRow(table, label));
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
