/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import static net.emustudio.application.TestCpu.mockCpu;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;

public class StudioFrameTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void firstPaintRelayoutsRootPaneAfterNativeGeometryChanges() {
        StudioFrame frame = createFrame(null);
        showFrame(frame);

        runOnEdt(() -> {
            Insets insets = frame.getInsets();
            Rectangle clientBounds = new Rectangle(insets.left, insets.top,
                    frame.getWidth() - insets.left - insets.right,
                    frame.getHeight() - insets.top - insets.bottom);
            frame.getRootPane().setBounds(clientBounds.x + 5, clientBounds.y + 25,
                    clientBounds.width + 10, clientBounds.height + 30);
            BufferedImage image = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();

            try {
                frame.paint(graphics);
            } finally {
                graphics.dispose();
            }

            assertEquals(clientBounds, frame.getRootPane().getBounds());
        });
    }

    @Test
    public void frameBuildsTitleTabsAndMenus() {
        StudioFrame frame = createFrame(null);

        showFrame(frame);

        JTabbedPane tabs = findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);
        JMenuBar menuBar = onEdt(frame::getJMenuBar);

        assertEquals("emuStudio [Demo computer]", onEdt(frame::getTitle));
        assertEquals(List.of(22, 44), onEdt(() -> frame.getIconImages().stream()
                .map(image -> image.getWidth(null))
                .collect(Collectors.toList())));
        assertEquals("Source code editor", onEdt(() -> tabs.getTitleAt(0)));
        assertEquals("Emulator", onEdt(() -> tabs.getTitleAt(1)));
        assertEquals("File", onEdt(() -> menuBar.getMenu(0).getText()));
        assertEquals("Edit", onEdt(() -> menuBar.getMenu(1).getText()));
        assertEquals("View", onEdt(() -> menuBar.getMenu(2).getText()));
        assertEquals("Project", onEdt(() -> menuBar.getMenu(3).getText()));
        assertEquals("Help", onEdt(() -> menuBar.getMenu(4).getText()));
        assertEquals(5, onEdt(menuBar::getMenuCount).intValue());
        JPopupMenu editMenu = onEdt(() -> menuBar.getMenu(1).getPopupMenu());
        List<String> editingItems = onEdt(() -> {
            List<String> labels = new ArrayList<>();
            for (java.awt.Component item : editMenu.getComponents()) {
                if (item instanceof JMenuItem) labels.add(((JMenuItem) item).getText());
            }
            return labels;
        });
        assertTrue(editingItems.containsAll(List.of("Reindent", "Toggle comment", "Column Selection Mode",
                "Go to line...", "Indentation...", "Token colors...", "Soft wrap", "Split view")));
        assertFalse(editingItems.contains("Text"));
        assertFalse(editingItems.contains("Selection"));
        assertFalse(editingItems.contains("Navigate"));
        assertFalse(editingItems.contains("Editing macros"));
        assertFalse(editingItems.contains("Find / replace in files…"));
        JCheckBoxMenuItem columnSelection = findComponent(editMenu, JCheckBoxMenuItem.class,
                item -> "Column Selection Mode".equals(item.getText()));
        assertEquals(editMenu, onEdt(columnSelection::getParent));
        JCheckBoxMenuItem softWrap = findComponent(editMenu, JCheckBoxMenuItem.class,
                item -> "Soft wrap".equals(item.getText()));
        assertEquals(editMenu, onEdt(softWrap::getParent));
        assertFalse(editingItems.contains("Editor display"));
    }

    @Test
    public void themeMenuAppliesAndSavesTheSelectedTheme() throws IOException {
        Path configFile = temporaryFolder.newFile("emuStudio.toml").toPath();
        Files.writeString(configFile, "theme = \"DARK\"\ntokenColorComment = " + Color.MAGENTA.getRGB() + "\n");
        AppSettings settings = AppSettings.fromFile(configFile, false);
        EmuStudioGui gui = new EmuStudioGui();
        LookAndFeel originalLookAndFeel = onEdt(UIManager::getLookAndFeel);

        try {
            runOnEdt(() -> gui.initialize(settings));
            StudioFrame frame = createFrame(null, null, null, settings, gui);
            showFrame(frame);
            TextEditorPane source = findComponent(frame.getContentPane(), TextEditorPane.class, pane -> true);
            RTextScrollPane scroll = findComponent(frame.getContentPane(), RTextScrollPane.class,
                    pane -> pane.getTextArea() == source);
            runOnEdt(() -> {
                JMenu view = frame.getJMenuBar().getMenu(2);
                JMenu theme = (JMenu) view.getItem(0);
                assertEquals("Theme", theme.getText());
                JRadioButtonMenuItem light = (JRadioButtonMenuItem) theme.getItem(0);
                JRadioButtonMenuItem dark = (JRadioButtonMenuItem) theme.getItem(1);
                assertEquals("Light", light.getText());
                assertEquals("Dark", dark.getText());
                assertTrue(dark.isSelected());
                Color darkBackground = source.getBackground();
                Color darkText = source.getForegroundForTokenType(TokenTypes.IDENTIFIER);
                assertNotEquals(Color.WHITE, darkBackground);
                assertNotEquals(Color.BLACK, darkText);
                assertEquals(darkBackground, scroll.getGutter().getBackground());
                assertEquals(Color.MAGENTA, source.getForegroundForTokenType(TokenTypes.COMMENT_MARKUP));
                Font zoomedFont = source.getFont().deriveFont(19f);
                source.setFont(zoomedFont);
                source.setText("NOP\nHLT\n");
                source.select(0, 3);

                light.doClick(0);
                assertFalse(FlatLaf.isLafDark());
                assertTrue(light.isSelected());
                assertFalse(dark.isSelected());
                assertEquals(Optional.of(AppSettings.Theme.LIGHT), AppSettings.fromFile(configFile, false).getTheme());
                assertEquals(Color.WHITE, source.getBackground());
                assertEquals(Color.BLACK, source.getForegroundForTokenType(TokenTypes.IDENTIFIER));
                assertEquals(Color.MAGENTA, source.getForegroundForTokenType(TokenTypes.COMMENT_MARKUP));

                dark.doClick(0);
                assertTrue(FlatLaf.isLafDark());
                assertTrue(dark.isSelected());
                assertFalse(light.isSelected());
                assertEquals(Optional.of(AppSettings.Theme.DARK), AppSettings.fromFile(configFile, false).getTheme());
                assertEquals(darkBackground, source.getBackground());
                assertEquals(darkText, source.getForegroundForTokenType(TokenTypes.IDENTIFIER));
                assertEquals(darkBackground, scroll.getGutter().getBackground());
                assertEquals(Color.MAGENTA, source.getForegroundForTokenType(TokenTypes.COMMENT_MARKUP));
                assertEquals(zoomedFont, source.getFont());
                assertEquals("NOP\nHLT\n", source.getText());
                assertEquals("NOP", source.getSelectedText());
            });
        } finally {
            onEdt(() -> {
                UIManager.setLookAndFeel(originalLookAndFeel);
                return null;
            });
        }
    }

    @Test
    public void editMenuAndFindShortcutFollowTheSelectedWorkspace() {
        StudioFrame frame = createFrame(null);
        showFrame(frame);
        JTabbedPane tabs = findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);

        runOnEdt(() -> {
            frame.setVisible(true);
            JMenu edit = frame.getJMenuBar().getMenu(1);
            assertTrue(edit.isEnabled());

            tabs.setSelectedIndex(1);
            assertFalse(edit.isEnabled());
            KeyEvent find = new KeyEvent(frame, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                    RTextArea.getDefaultModifier(), KeyEvent.VK_F, 'f');
            assertFalse(SwingUtilities.processKeyBindings(find));

            tabs.setSelectedIndex(0);
            assertTrue(edit.isEnabled());
            assertTrue(SwingUtilities.processKeyBindings(find));
        });
    }

    @Test
    public void editShortcutsResolveToEditorActions() {
        JFrame frame = showFrame(createFrame(null));
        TextEditorPane pane = findComponent(frame.getContentPane(), TextEditorPane.class, editor -> true);
        JMenu edit = onEdt(() -> frame.getJMenuBar().getMenu(1));
        JMenuItem reindent = findComponent(edit.getPopupMenu(), JMenuItem.class, item -> "Reindent".equals(item.getText()));
        JMenuItem toggleComment = findComponent(edit.getPopupMenu(), JMenuItem.class,
                item -> "Toggle comment".equals(item.getText()));
        int shortcut = RTextArea.getDefaultModifier();
        boolean mac = RTextArea.isOSX();
        KeyStroke redoKey = KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcut | KeyEvent.SHIFT_DOWN_MASK);
        KeyStroke deleteKey = KeyStroke.getKeyStroke(mac ? KeyEvent.VK_BACK_SPACE : KeyEvent.VK_Y, shortcut);

        runOnEdt(() -> {
            assertEquals(edit.getPopupMenu(), reindent.getParent());
            assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_I, KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK),
                    reindent.getAccelerator());
            assertEquals(edit.getPopupMenu(), toggleComment.getParent());
            assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, shortcut), toggleComment.getAccelerator());
            assertNull(pane.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_D, shortcut)));
            assertEquals(redoKey, edit.getItem(1).getAccelerator());
            assertEquals(KeyStroke.getKeyStroke(mac ? KeyEvent.VK_W : KeyEvent.VK_F4, shortcut),
                    frame.getJMenuBar().getMenu(0).getItem(2).getAccelerator());

            pane.setText("NOP\nHLT");
            pane.discardAllEdits();
            pane.setCaretPosition(0);
            invokeEditorBinding(pane, deleteKey);
            assertEquals("HLT", pane.getText());
            pane.undoLastAction();
            assertEquals("NOP\nHLT", pane.getText());
            invokeEditorBinding(pane, redoKey);
            assertEquals("HLT", pane.getText());
        });
    }

    private void invokeEditorBinding(TextEditorPane pane, KeyStroke stroke) {
        Action action = pane.getActionMap().get(pane.getInputMap().get(stroke));
        KeyEvent event = new KeyEvent(pane, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                stroke.getModifiers(), stroke.getKeyCode(), KeyEvent.CHAR_UNDEFINED);
        assertTrue(SwingUtilities.notifyAction(action, stroke, event, pane, stroke.getModifiers()));
    }

    @Test
    public void openedFileUpdatesWindowTitleAndKeepsWorkspaceTabStable() throws IOException {
        Path sourceFile = temporaryFolder.newFile("program.asm").toPath();
        Files.writeString(sourceFile, "NOP");

        StudioFrame frame = createFrame(sourceFile);

        showFrame(frame);

        JTabbedPane tabs = findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);
        assertEquals("Source code editor", onEdt(() -> tabs.getTitleAt(0)));
        assertEquals("emuStudio [Demo computer] — program.asm", onEdt(frame::getTitle));
    }

    @Test
    public void doubleClickingDebugRowOpensAnnotatedSourcePosition() throws Exception {
        Path sourceFile = temporaryFolder.newFile("linked.asm").toPath();
        Files.writeString(sourceFile, "NOP\nHLT\n");
        VirtualComputer computer = mock(VirtualComputer.class);
        ComputerConfig computerConfig = mock(ComputerConfig.class);
        MemoryContext<?> memoryContext = mock(MemoryContext.class);
        MemoryAnnotations annotations = new MemoryAnnotations();
        annotations.put(new MemoryAnnotations.Entry(4, 1, 12, 13, "source", "",
                SourceCodePosition.of(2, 0, sourceFile.toString())));
        CPU sessionCpu = mockCpu();
        when(sessionCpu.getAddressSpaceSize()).thenReturn(256);
        when(sessionCpu.getDecoder()).thenReturn(address ->
                net.emustudio.emulib.plugin.cpu.DecodedInstruction.of(address, 1, "NOP", "00"));
        when(net.emustudio.application.TestCpu.context(sessionCpu).getInstructionLocation()).thenReturn(12);
        when(memoryContext.getSize()).thenReturn(256);
        DebuggerSession session = new DebuggerSession(sessionCpu, "Test CPU", net.emustudio.application.TestCpu.context(sessionCpu), memoryContext, null, annotations);
        net.emustudio.application.emulation.EmulationController machineExecution = net.emustudio.application.TestCpu.execution(session);

        when(computerConfig.getName()).thenReturn("Demo computer");
        when(computer.getComputerConfig()).thenReturn(computerConfig);
        when(computer.getCompiler()).thenReturn(Optional.empty());
        when(computer.getCPU()).thenReturn(Optional.of(sessionCpu));
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of());

        StudioFrame frame = onEdt(() -> new StudioFrame(
                computer, machineExecution, new CompilerSession(null, null, List.of()), new AppSettings(com.electronwill.nightconfig.core.Config.inMemory(), false), mock(Dialogs.class), memoryContext, null, new EmuStudioGui()
        ));
        showFrame(frame);
        JTabbedPane tabs = findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);
        JTable debugTable = findComponent(frame.getContentPane(), JTable.class, table -> true);
        TextEditorPane textEditor = findComponent(frame.getContentPane(), TextEditorPane.class, editor -> true);

        runOnEdt(() -> {
            tabs.setSelectedIndex(1);
            DebugTableModel model = (DebugTableModel) debugTable.getModel();
            int row = java.util.stream.IntStream.range(0, model.getRowCount())
                    .filter(index -> model.getLocationAt(index) == 12).findFirst().orElseThrow();
            Rectangle cell = debugTable.getCellRect(row, 0, true);
            debugTable.dispatchEvent(new MouseEvent(
                    debugTable, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                    cell.x + 5, cell.y + 5, 2, false, MouseEvent.BUTTON1
            ));
        });

        assertEquals(0, onEdt(tabs::getSelectedIndex).intValue());
        assertEquals("Source code editor", onEdt(() -> tabs.getTitleAt(0)));
        assertEquals("emuStudio [Demo computer] — linked.asm", onEdt(frame::getTitle));
        assertEquals(onEdt(() -> textEditor.getLineStartOffset(1)), onEdt(textEditor::getCaretPosition));
        machineExecution.close();
        session.close();
    }

    @Test
    public void closeMachineAttemptsEveryCloseAndReportsFirstFailure() {
        CompilerSession compilation = mock(CompilerSession.class);
        net.emustudio.application.emulation.EmulationController emulation =
                mock(net.emustudio.application.emulation.EmulationController.class);
        VirtualComputer computer = mock(VirtualComputer.class);
        IllegalStateException compilationFailure = new IllegalStateException("compiler");
        IllegalStateException emulationFailure = new IllegalStateException("debugger");
        doThrow(compilationFailure).when(compilation).close();
        doThrow(emulationFailure).when(emulation).close();

        try {
            StudioFrame.closeMachine(compilation, emulation, computer);
            throw new AssertionError("Expected close failure");
        } catch (IllegalStateException failure) {
            assertEquals(compilationFailure, failure);
            assertEquals(List.of(emulationFailure), List.of(failure.getSuppressed()));
        }
        verify(emulation).close();
        verify(computer).close();
    }

    private StudioFrame createFrame(Path fileName) {
        return createFrame(fileName, null, null);
    }

    @Test
    public void enteringEmulatorSelectsDebuggerTab() throws Exception {
        CPU cpu = mockCpu();
        try (DebuggerSession session = new DebuggerSession(cpu, "Test CPU", net.emustudio.application.TestCpu.context(cpu), null, null, new MemoryAnnotations());
             net.emustudio.application.emulation.EmulationController machineExecution = net.emustudio.application.TestCpu.execution(session)) {
            StudioFrame frame = createFrame(null, session, machineExecution);
            showFrame(frame);
            JTabbedPane workspace = findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);
            JTabbedPane views = findComponent(frame.getContentPane(), JTabbedPane.class,
                    pane -> "debuggerViews".equals(pane.getName()));
            runOnEdt(() -> {
                views.setSelectedIndex(views.indexOfTab("Recording"));
                workspace.setSelectedIndex(1);
            });
            assertEquals("Debugger", onEdt(() -> views.getTitleAt(views.getSelectedIndex())));
            runOnEdt(() -> {
                views.setSelectedIndex(views.indexOfTab("Recording"));
                workspace.setSelectedIndex(0);
                workspace.setSelectedIndex(1);
            });
            assertEquals("Debugger", onEdt(() -> views.getTitleAt(views.getSelectedIndex())));
        }
    }

    private StudioFrame createFrame(Path fileName, DebuggerSession session,
                                    net.emustudio.application.emulation.EmulationController machineExecution) {
        return createFrame(fileName, session, machineExecution,
                new AppSettings(com.electronwill.nightconfig.core.Config.inMemory(), false), new EmuStudioGui());
    }

    private StudioFrame createFrame(Path fileName, DebuggerSession session,
                                    net.emustudio.application.emulation.EmulationController machineExecution,
                                    AppSettings settings, EmuStudioGui gui) {
        VirtualComputer computer = mock(VirtualComputer.class);
        ComputerConfig computerConfig = mock(ComputerConfig.class);

        when(computerConfig.getName()).thenReturn("Demo computer");
        when(computer.getComputerConfig()).thenReturn(computerConfig);
        when(computer.getCompiler()).thenReturn(Optional.empty());
        when(computer.getCPU()).thenReturn(Optional.empty());
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of());
        if (session != null) {
            when(computer.getCPU()).thenReturn(Optional.of(session.cpu));
        }
        net.emustudio.application.emulation.EmulationController emulation = machineExecution != null
                ? machineExecution : new net.emustudio.application.emulation.EmulationController(null, null, null, List.of());

        return onEdt(() -> new StudioFrame(
                computer,
                emulation,
                new CompilerSession(null, null, List.of()),
                settings,
                mock(Dialogs.class),
                null,
                fileName,
                gui
        ));
    }

}
