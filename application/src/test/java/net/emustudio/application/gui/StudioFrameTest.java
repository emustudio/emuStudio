/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.electronwill.nightconfig.core.Config;
import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.execution;
import static net.emustudio.application.TestCpu.mockCpu;
import static org.fife.ui.rsyntaxtextarea.TokenTypes.COMMENT_MARKUP;
import static org.fife.ui.rsyntaxtextarea.TokenTypes.IDENTIFIER;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class StudioFrameTest extends AbstractSwingTest {
    private static final int GOLD = 0xFFD700;
    private static final int BLACK = 0x000000;

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void firstPaintRelayoutsTheRootPaneAfterNativeGeometryChanges() {
        StudioFrame frame = showStudio((Path) null);
        Rectangle client = onEdt(() -> {
            Insets insets = frame.getInsets();
            return new Rectangle(insets.left, insets.top, frame.getWidth() - insets.left - insets.right,
                    frame.getHeight() - insets.top - insets.bottom);
        });
        runOnEdt(() -> frame.getRootPane().setBounds(client.x + 5, client.y + 25, client.width + 10, client.height + 30));

        runOnEdt(() -> {
            Graphics2D graphics = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB)
                    .createGraphics();
            frame.paint(graphics);
            graphics.dispose();
        });

        assertEquals(client, onEdt(() -> frame.getRootPane().getBounds()));
    }

    @Test
    public void titleNamesTheComputerAndTheOpenedSourceFileWhileTabsStayStable() throws Exception {
        Path source = temporaryFolder.newFile("program.asm").toPath();
        Files.writeString(source, "NOP");

        StudioFrame empty = showStudio((Path) null);
        StudioFrame opened = showStudio(source);

        assertEquals("emuStudio [Demo computer]", onEdt(empty::getTitle));
        assertEquals("emuStudio [Demo computer] — program.asm", onEdt(opened::getTitle));
        assertEquals(List.of("Source code editor", "Emulator"), tabTitles(workspace(opened)));
    }

    @Test
    public void menusOfferOnlyTheCuratedEditorCommands() {
        StudioFrame frame = showStudio((Path) null);

        List<String> menus = onEdt(() -> {
            List<String> titles = new ArrayList<>();
            for (int i = 0; i < frame.getJMenuBar().getMenuCount(); i++) titles.add(frame.getJMenuBar().getMenu(i).getText());
            return titles;
        });
        List<String> editItems = onEdt(() -> {
            List<String> labels = new ArrayList<>();
            for (Component item : frame.getJMenuBar().getMenu(1).getPopupMenu().getComponents()) {
                if (item instanceof JMenuItem) labels.add(((JMenuItem) item).getText());
            }
            return labels;
        });

        assertEquals(List.of("File", "Edit", "View", "Project", "Help"), menus);
        assertTrue(editItems.containsAll(List.of("Reindent", "Toggle comment", "Column Selection Mode",
                "Go to line...", "Indentation...", "Token colors...", "Soft wrap", "Split view")));
        assertTrue(Collections.disjoint(editItems, List.of("Text", "Selection", "Navigate", "Editing macros",
                "Find / replace in files…", "Editor display")));
    }

    @Test
    public void themeMenuSwitchesTheEditorPaletteAndSavesTheChoiceWithoutLosingEditorState() throws Exception {
        Path configFile = temporaryFolder.newFile("emuStudio.toml").toPath();
        Files.writeString(configFile, "theme = \"DARK\"\ntokenColorComment = " + Color.MAGENTA.getRGB() + "\n");
        AppSettings settings = AppSettings.fromFile(configFile, false);
        EmuStudioGui gui = new EmuStudioGui();
        LookAndFeel originalLookAndFeel = onEdt(UIManager::getLookAndFeel);
        try {
            runOnEdt(() -> gui.initialize(settings));
            StudioFrame frame = showStudio(null, null, null, null, settings, gui);
            TextEditorPane source = findComponent(frame.getContentPane(), TextEditorPane.class, pane -> true);
            RTextScrollPane scroll = findComponent(frame.getContentPane(), RTextScrollPane.class,
                    pane -> pane.getTextArea() == source);
            JMenu theme = onEdt(() -> (JMenu) frame.getJMenuBar().getMenu(2).getItem(0));
            JRadioButtonMenuItem light = onEdt(() -> (JRadioButtonMenuItem) theme.getItem(0));
            JRadioButtonMenuItem dark = onEdt(() -> (JRadioButtonMenuItem) theme.getItem(1));
            List<Color> darkPalette = palette(source);
            Font zoomedFont = onEdt(() -> source.getFont().deriveFont(19f));
            runOnEdt(() -> {
                source.setFont(zoomedFont);
                source.setText("NOP\nHLT\n");
                source.select(0, 3);
            });

            assertEquals(List.of("Theme", "Light", "Dark"), onEdt(() -> List.of(theme.getText(), light.getText(), dark.getText())));
            assertTrue(onEdt(dark::isSelected));
            assertNotEquals(Color.WHITE, darkPalette.get(0));
            assertNotEquals(Color.BLACK, darkPalette.get(1));
            assertEquals(Color.MAGENTA, darkPalette.get(2));

            triggerButton(light);

            assertFalse(onEdt(FlatLaf::isLafDark));
            assertEquals(List.of(true, false), onEdt(() -> List.of(light.isSelected(), dark.isSelected())));
            assertEquals(Optional.of(AppSettings.Theme.LIGHT), AppSettings.fromFile(configFile, false).getTheme());
            assertEquals(List.of(Color.WHITE, Color.BLACK, Color.MAGENTA), palette(source));

            triggerButton(dark);

            assertTrue(onEdt(FlatLaf::isLafDark));
            assertEquals(List.of(false, true), onEdt(() -> List.of(light.isSelected(), dark.isSelected())));
            assertEquals(Optional.of(AppSettings.Theme.DARK), AppSettings.fromFile(configFile, false).getTheme());
            assertEquals(darkPalette, palette(source));
            assertEquals(darkPalette.get(0), onEdt(() -> scroll.getGutter().getBackground()));
            assertEquals(zoomedFont, onEdt(source::getFont));
            assertEquals("NOP\nHLT\n", onEdt(source::getText));
            assertEquals("NOP", onEdt(source::getSelectedText));
        } finally {
            restoreLookAndFeel(originalLookAndFeel);
        }
    }

    @Test
    public void aboutMenuIconFollowsTheTheme() {
        EmuStudioGui gui = new EmuStudioGui();
        JFrame parent = onEdt(() -> new JFrame("parent"));
        Icon icon = onEdt(() -> new JMenuItem(StudioFrame.aboutAction(parent, gui)).getIcon());
        LookAndFeel originalLookAndFeel = onEdt(UIManager::getLookAndFeel);
        try {
            int[] dark = iconPixelsUnderTheme(icon, parent, gui, AppSettings.Theme.DARK);
            int[] light = iconPixelsUnderTheme(icon, parent, gui, AppSettings.Theme.LIGHT);

            assertTrue(hasColor(dark, GOLD));
            assertFalse(hasColor(light, GOLD));
            assertTrue(hasColor(light, BLACK));
            assertTrue(hasOpaqueWhite(dark));
            assertTrue(hasOpaqueWhite(light));
        } finally {
            restoreLookAndFeel(originalLookAndFeel);
        }
    }

    @Test
    public void editMenuAndFindShortcutFollowTheSelectedWorkspace() {
        StudioFrame frame = showStudio((Path) null);
        JTabbedPane tabs = workspace(frame);
        JMenu edit = onEdt(() -> frame.getJMenuBar().getMenu(1));
        KeyEvent find = new KeyEvent(frame, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                RTextArea.getDefaultModifier(), KeyEvent.VK_F, 'f');
        runOnEdt(() -> frame.setVisible(true));

        runOnEdt(() -> tabs.setSelectedIndex(1));

        assertFalse(onEdt(edit::isEnabled));
        assertFalse(onEdt(() -> SwingUtilities.processKeyBindings(find)));

        runOnEdt(() -> tabs.setSelectedIndex(0));

        assertTrue(onEdt(edit::isEnabled));
        assertTrue(onEdt(() -> SwingUtilities.processKeyBindings(find)));
    }

    @Test
    public void editShortcutsResolveToEditorActions() {
        StudioFrame frame = showStudio((Path) null);
        TextEditorPane pane = findComponent(frame.getContentPane(), TextEditorPane.class, editor -> true);
        JMenu edit = onEdt(() -> frame.getJMenuBar().getMenu(1));
        JMenuItem reindent = findComponent(edit.getPopupMenu(), JMenuItem.class, item -> "Reindent".equals(item.getText()));
        JMenuItem toggleComment = findComponent(edit.getPopupMenu(), JMenuItem.class,
                item -> "Toggle comment".equals(item.getText()));
        int shortcut = RTextArea.getDefaultModifier();
        boolean mac = RTextArea.isOSX();
        KeyStroke redoKey = KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcut | KeyEvent.SHIFT_DOWN_MASK);
        KeyStroke deleteLineKey = KeyStroke.getKeyStroke(mac ? KeyEvent.VK_BACK_SPACE : KeyEvent.VK_Y, shortcut);
        runOnEdt(() -> {
            pane.setText("NOP\nHLT");
            pane.discardAllEdits();
            pane.setCaretPosition(0);
        });

        invokeEditorBinding(pane, deleteLineKey);
        String deleted = onEdt(pane::getText);
        runOnEdt(pane::undoLastAction);
        String undone = onEdt(pane::getText);
        invokeEditorBinding(pane, redoKey);

        assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_I, KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK),
                onEdt(reindent::getAccelerator));
        assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, shortcut), onEdt(toggleComment::getAccelerator));
        assertEquals(redoKey, onEdt(() -> edit.getItem(1).getAccelerator()));
        assertEquals(KeyStroke.getKeyStroke(mac ? KeyEvent.VK_W : KeyEvent.VK_F4, shortcut),
                onEdt(() -> frame.getJMenuBar().getMenu(0).getItem(2).getAccelerator()));
        assertNull(onEdt(() -> pane.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_D, shortcut))));
        assertEquals("HLT", deleted);
        assertEquals("NOP\nHLT", undone);
        assertEquals("HLT", onEdt(pane::getText));
    }

    @Test
    public void doubleClickingADebugRowOpensItsAnnotatedSourcePosition() throws Exception {
        Path sourceFile = temporaryFolder.newFile("linked.asm").toPath();
        Files.writeString(sourceFile, "NOP\nHLT\n");
        MemoryAnnotations annotations = new MemoryAnnotations();
        annotations.put(new MemoryAnnotations.Entry(4, 1, 12, 13, "source", "",
                SourceCodePosition.of(2, 0, sourceFile.toString())));
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(256);
        when(cpu.getDecoder()).thenReturn(address -> DecodedInstruction.of(address, 1, "NOP", "00"));
        when(context(cpu).getInstructionLocation()).thenReturn(12);
        MemoryContext<?> memory = mock(MemoryContext.class);
        when(memory.getSize()).thenReturn(256);
        try (DebuggerSession session = new DebuggerSession(cpu, "Test CPU", context(cpu), memory, null, annotations);
             EmulationController emulation = execution(session)) {
            StudioFrame frame = showStudio(cpu, emulation, memory, null, inMemorySettings(), new EmuStudioGui());
            JTabbedPane tabs = workspace(frame);
            JTable debugTable = findComponent(frame.getContentPane(), JTable.class, table -> true);
            TextEditorPane textEditor = findComponent(frame.getContentPane(), TextEditorPane.class, editor -> true);
            runOnEdt(() -> tabs.setSelectedIndex(1));

            runOnEdt(() -> {
                DebugTableModel model = (DebugTableModel) debugTable.getModel();
                int row = IntStream.range(0, model.getRowCount())
                        .filter(index -> model.getLocationAt(index) == 12).findFirst().orElseThrow();
                Rectangle cell = debugTable.getCellRect(row, 0, true);
                debugTable.dispatchEvent(new MouseEvent(debugTable, MouseEvent.MOUSE_CLICKED,
                        System.currentTimeMillis(), 0, cell.x + 5, cell.y + 5, 2, false, MouseEvent.BUTTON1));
            });

            assertEquals(0, onEdt(tabs::getSelectedIndex).intValue());
            assertEquals("emuStudio [Demo computer] — linked.asm", onEdt(frame::getTitle));
            assertEquals(onEdt(() -> textEditor.getLineStartOffset(1)), onEdt(textEditor::getCaretPosition));
        }
    }

    @Test
    public void closeMachineAttemptsEveryCloseAndReportsTheFirstFailure() {
        CompilerSession compilation = mock(CompilerSession.class);
        EmulationController emulation = mock(EmulationController.class);
        VirtualComputer computer = mock(VirtualComputer.class);
        IllegalStateException compilationFailure = new IllegalStateException("compiler");
        IllegalStateException emulationFailure = new IllegalStateException("debugger");
        doThrow(compilationFailure).when(compilation).close();
        doThrow(emulationFailure).when(emulation).close();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> StudioFrame.closeMachine(compilation, emulation, computer));

        assertSame(compilationFailure, failure);
        assertEquals(List.of(emulationFailure), List.of(failure.getSuppressed()));
        verify(computer).close();
    }

    @Test
    public void enteringTheEmulatorAlwaysSelectsTheDebuggerTab() throws Exception {
        CPU cpu = mockCpu();
        try (DebuggerSession session = new DebuggerSession(cpu, "Test CPU", context(cpu), null, null, new MemoryAnnotations());
             EmulationController emulation = execution(session)) {
            StudioFrame frame = showStudio(cpu, emulation, null, null, inMemorySettings(), new EmuStudioGui());
            JTabbedPane workspace = workspace(frame);
            JTabbedPane views = findComponent(frame.getContentPane(), JTabbedPane.class,
                    pane -> "debuggerViews".equals(pane.getName()));

            runOnEdt(() -> {
                views.setSelectedIndex(views.indexOfTab("Recording"));
                workspace.setSelectedIndex(1);
            });
            String firstEntry = onEdt(() -> views.getTitleAt(views.getSelectedIndex()));
            runOnEdt(() -> {
                views.setSelectedIndex(views.indexOfTab("Recording"));
                workspace.setSelectedIndex(0);
                workspace.setSelectedIndex(1);
            });

            assertEquals("Debugger", firstEntry);
            assertEquals("Debugger", onEdt(() -> views.getTitleAt(views.getSelectedIndex())));
        }
    }

    private StudioFrame showStudio(Path file) {
        return showStudio(null, null, null, file, inMemorySettings(), new EmuStudioGui());
    }

    private StudioFrame showStudio(CPU cpu, EmulationController emulation, MemoryContext<?> memory, Path file,
                                   AppSettings settings, EmuStudioGui gui) {
        VirtualComputer computer = mock(VirtualComputer.class);
        ComputerConfig computerConfig = mock(ComputerConfig.class);
        when(computerConfig.getName()).thenReturn("Demo computer");
        when(computer.getComputerConfig()).thenReturn(computerConfig);
        when(computer.getCompiler()).thenReturn(Optional.empty());
        when(computer.getCPU()).thenReturn(Optional.ofNullable(cpu));
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of());
        EmulationController controller = emulation != null ? emulation : new EmulationController(null, null, null, List.of());

        StudioFrame frame = onEdt(() -> new StudioFrame(computer, controller, new CompilerSession(null, null, List.of()),
                settings, mock(Dialogs.class), memory, file, gui));
        showFrame(frame);
        return frame;
    }

    private static AppSettings inMemorySettings() {
        return new AppSettings(Config.inMemory(), false);
    }

    private JTabbedPane workspace(StudioFrame frame) {
        return findComponent(frame.getContentPane(), JTabbedPane.class, pane -> true);
    }

    private List<String> tabTitles(JTabbedPane tabs) {
        return onEdt(() -> List.of(tabs.getTitleAt(0), tabs.getTitleAt(1)));
    }

    private List<Color> palette(TextEditorPane source) {
        return onEdt(() -> List.of(source.getBackground(), source.getForegroundForTokenType(IDENTIFIER),
                source.getForegroundForTokenType(COMMENT_MARKUP)));
    }

    private void restoreLookAndFeel(LookAndFeel lookAndFeel) {
        onEdt(() -> {
            UIManager.setLookAndFeel(lookAndFeel);
            return null;
        });
    }

    private int[] iconPixelsUnderTheme(Icon icon, Component owner, EmuStudioGui gui, AppSettings.Theme theme) {
        AppSettings settings = inMemorySettings();
        settings.set(AppSettings.KEY_THEME, theme.name());
        return onEdt(() -> {
            gui.setTheme(settings);
            BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            try {
                icon.paintIcon(owner, graphics, 0, 0);
            } finally {
                graphics.dispose();
            }
            return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        });
    }

    private static boolean hasColor(int[] pixels, int rgb) {
        return Arrays.stream(pixels).anyMatch(pixel -> (pixel >>> 24) != 0 && (pixel & 0xFFFFFF) == rgb);
    }

    private static boolean hasOpaqueWhite(int[] pixels) {
        return Arrays.stream(pixels).anyMatch(pixel -> pixel == 0xFFFFFFFF);
    }

    private void invokeEditorBinding(TextEditorPane pane, KeyStroke stroke) {
        boolean handled = onEdt(() -> {
            Action action = pane.getActionMap().get(pane.getInputMap().get(stroke));
            KeyEvent event = new KeyEvent(pane, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                    stroke.getModifiers(), stroke.getKeyCode(), KeyEvent.CHAR_UNDEFINED);
            return SwingUtilities.notifyAction(action, stroke, event, pane, stroke.getModifiers());
        });
        assertTrue(handled);
    }
}
