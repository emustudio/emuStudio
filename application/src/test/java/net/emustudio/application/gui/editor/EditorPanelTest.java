/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rtextarea.RTextArea;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.Constants.FONT_CODE;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class EditorPanelTest extends AbstractSwingTest {
    private static final KeyStroke ZOOM_OUT = KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, KeyEvent.CTRL_DOWN_MASK);
    private static final KeyStroke ZOOM_IN = KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, KeyEvent.CTRL_DOWN_MASK);

    @Rule public TemporaryFolder files = new TemporaryFolder();
    private final Dialogs dialogs = mock(Dialogs.class);

    @Test
    public void findToggleFollowsTheSearchBarWhicheverWayItOpensOrCloses() {
        TabbedEditor editor = editor();
        EditorPanel panel = panel(editor);
        runOnEdt(() -> showInFrame(panel).setVisible(true));
        JToggleButton find = findToggleButtonByTooltip(panel, "Find text...");

        triggerButton(find);
        List<Boolean> toggledOn = searchBarAndToggle(editor, find);
        triggerButton(find);
        List<Boolean> toggledOff = searchBarAndToggle(editor, find);
        runOnEdt(() -> panel.getFindAction().actionPerformed(new ActionEvent(panel, 0, "Find")));
        List<Boolean> findAction = searchBarAndToggle(editor, find);
        triggerButton(findButtonByTooltip(panel, "Close search"));
        List<Boolean> closed = searchBarAndToggle(editor, find);
        runOnEdt(() -> panel.getReplaceAction().actionPerformed(new ActionEvent(panel, 0, "Replace")));

        assertEquals(List.of(true, true), toggledOn);
        assertEquals(List.of(false, false), toggledOff);
        assertEquals(List.of(true, true), findAction);
        assertEquals(List.of(false, false), closed);
        assertEquals(List.of(true, true), searchBarAndToggle(editor, find));
    }

    @Test
    public void replacementControlsAppearWithoutLosingTheQueryOrCrowdingTheSource() {
        TabbedEditor editor = editor();
        EditorPanel panel = panel(editor);
        JFrame frame = showInFrame(panel);
        runOnEdt(() -> {
            frame.setSize(1000, 650);
            panel.getFindAction().actionPerformed(new ActionEvent(panel, 0, "Find"));
            frame.validate();
        });
        JTextField query = findComponent(panel, JTextField.class,
                field -> "Find text".equals(field.getAccessibleContext().getAccessibleName()));
        JTextField replacement = findComponent(panel, JTextField.class,
                field -> "Replacement text".equals(field.getAccessibleContext().getAccessibleName()));
        int findOnlyHeight = onEdt(editor.searchBar()::getHeight);
        boolean replacementShownAtFirst = onEdt(replacement::isVisible);

        setText(query, "counter");
        triggerButton(findToggleButtonByTooltip(editor.searchBar(), "Show replacement controls"));
        runOnEdt(frame::validate);
        int replaceHeight = onEdt(editor.searchBar()::getHeight);
        int sourceHeight = onEdt(() -> editor.getView().getHeight());
        runOnEdt(() -> panel.getFindAction().actionPerformed(new ActionEvent(panel, 0, "Find")));
        boolean replacementShownAfterFind = onEdt(replacement::isVisible);
        runOnEdt(() -> panel.getReplaceAction().actionPerformed(new ActionEvent(panel, 0, "Replace")));

        assertFalse(replacementShownAtFirst);
        assertTrue(replaceHeight > findOnlyHeight);
        assertTrue(replaceHeight < 120);
        assertTrue(sourceHeight > 300);
        assertFalse(replacementShownAfterFind);
        assertTrue(onEdt(replacement::isVisible));
        assertEquals("counter", onEdt(query::getText));
    }

    @Test
    public void zoomComboFollowsShortcutsAndCtrlWheelAndStopsAtTheLimits() {
        TabbedEditor editor = editor();
        EditorPanel panel = panel(editor);
        JComboBox<?> zoom = zoomCombo(panel);
        TextEditorPane text = findComponent(panel, TextEditorPane.class, component -> true);
        float baseSize = FONT_CODE.getSize2D();

        runOnEdt(() -> zoom.setSelectedItem("200%"));
        float chosen = onEdt(editor::getFontSize);
        for (KeyStroke key : List.of(
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, KeyEvent.CTRL_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, KeyEvent.CTRL_DOWN_MASK | KeyEvent.SHIFT_DOWN_MASK),
                ZOOM_IN,
                KeyStroke.getKeyStroke(KeyEvent.VK_ADD, KeyEvent.CTRL_DOWN_MASK))) {
            press(text, key);
        }
        float zoomedIn = onEdt(editor::getFontSize);
        press(text, ZOOM_OUT);
        press(text, KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, KeyEvent.CTRL_DOWN_MASK));
        float zoomedOut = onEdt(editor::getFontSize);
        Object shownAfterShortcuts = onEdt(zoom::getSelectedItem);
        JScrollPane scroll = (JScrollPane) onEdt(((JTabbedPane) editor.getView())::getSelectedComponent);
        runOnEdt(() -> scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), KeyEvent.CTRL_DOWN_MASK, 0, 0, 0, false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1)));
        float wheeledIn = onEdt(editor::getFontSize);
        runOnEdt(() -> editor.setFontSize(0));
        press(text, ZOOM_OUT);
        Object shownAtMinimum = onEdt(zoom::getSelectedItem);
        runOnEdt(() -> editor.setFontSize(1000));
        press(text, ZOOM_IN);

        assertEquals(baseSize * 2, chosen, 0.001f);
        assertEquals(baseSize * 2 + 4, zoomedIn, 0.001f);
        assertEquals(baseSize * 2 + 2, zoomedOut, 0.001f);
        assertEquals(Math.round(zoomedOut * 100 / baseSize) + "%", shownAfterShortcuts);
        assertEquals(zoomedOut + 1, wheeledIn, 0.001f);
        assertEquals("30%", shownAtMinimum);
        assertEquals(baseSize * 3.5f, onEdt(editor::getFontSize), 0.001f);
        assertEquals("350%", onEdt(zoom::getSelectedItem));
    }

    @Test
    public void zoomComboShowsTheZoomOfTheSelectedTab() {
        TabbedEditor editor = editor();
        JComboBox<?> zoom = zoomCombo(panel(editor));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        runOnEdt(() -> zoom.setSelectedItem("350%"));

        runOnEdt(editor::newFile);
        Object newTab = onEdt(zoom::getSelectedItem);
        runOnEdt(() -> tabs.setSelectedIndex(0));
        Object firstTab = onEdt(zoom::getSelectedItem);
        runOnEdt(editor::closeCurrent);
        Object afterClosingTheZoomedTab = onEdt(zoom::getSelectedItem);
        runOnEdt(() -> zoom.setSelectedItem("200%"));
        runOnEdt(editor::closeCurrent);

        assertEquals("100%", newTab);
        assertEquals("350%", firstTab);
        assertEquals("100%", afterClosingTheZoomedTab);
        assertEquals("100%", onEdt(zoom::getSelectedItem));
    }

    @Test
    public void customZoomAcceptsPercentagesClampsThemAndRestoresInvalidInput() {
        TabbedEditor editor = editor();
        JComboBox<?> zoom = zoomCombo(panel(editor));
        JTextField input = onEdt(() -> (JTextField) zoom.getEditor().getEditorComponent());
        float baseSize = FONT_CODE.getSize2D();

        for (String value : List.of("113", " 113 % ", "", "abc", "NaN", "100%%", "99999999999999999")) {
            enter(input, value);
            assertEquals(value, baseSize * 1.13f, onEdt(editor::getFontSize), 0.001f);
            assertEquals(value, List.of("113%", "113%"), onEdt(() -> List.of(zoom.getSelectedItem(), input.getText())));
        }
        enter(input, "10");
        String belowMinimum = onEdt(input::getText);
        enter(input, "500%");

        assertEquals("30%", belowMinimum);
        assertEquals("350%", onEdt(input::getText));
    }

    @Test
    public void confirmSaveSavesTheEditedFileWhenTheUserAgrees() throws Exception {
        Path source = files.newFile("program.asm").toPath();

        boolean confirmed = confirmSaveAfterEditing(source, Dialogs.Answer.YES);

        assertTrue(confirmed);
        assertEquals("edited", Files.readString(source));
    }

    @Test
    public void confirmSaveLeavesTheFileUnchangedWhenTheUserCancels() throws Exception {
        Path source = files.newFile("program.asm").toPath();

        boolean confirmed = confirmSaveAfterEditing(source, Dialogs.Answer.CANCEL);

        assertFalse(confirmed);
        assertEquals("", Files.readString(source));
    }

    @Test
    public void compilerOutputStartsAtAQuarterOfTheHeightAndKeepsTheUsersHeightOnResize() {
        EditorPanel panel = panel(editor());
        JFrame frame = showFrame(onEdt(JFrame::new));
        JSplitPane split = findComponent(panel, JSplitPane.class, component -> true);
        runOnEdt(() -> {
            frame.setSize(1000, 650);
            frame.setVisible(true);
            // Showing may precede layout at the final window size.
            frame.setContentPane(panel);
            frame.validate();
        });

        int initialHeight = onEdt(() -> {
            frame.validate();
            return split.getBottomComponent().getHeight();
        });
        int expectedInitialHeight = onEdt(() -> (split.getHeight() - split.getDividerSize()) / 4);
        runOnEdt(() -> {
            split.setDividerLocation(split.getDividerLocation() - 40);
            frame.validate();
            frame.setSize(1100, 750);
            frame.validate();
        });
        runOnEdt(frame::validate);

        assertEquals(expectedInitialHeight, initialHeight);
        assertEquals(initialHeight + 40, (int) onEdt(() -> split.getBottomComponent().getHeight()));
    }

    @Test
    public void draggingTheCompilerOutputDividerResizesTheSourceOnlyOnRelease() {
        EditorPanel panel = panel(editor());
        JFrame frame = showInFrame(panel);
        JSplitPane split = findComponent(panel, JSplitPane.class, component -> true);
        runOnEdt(() -> {
            frame.setSize(1000, 650);
            frame.validate();
            split.setDividerLocation(350);
            frame.validate();
        });
        BasicSplitPaneDivider divider = onEdt(() -> ((BasicSplitPaneUI) split.getUI()).getDivider());
        int sourceHeight = onEdt(() -> split.getTopComponent().getHeight());
        int location = onEdt(split::getDividerLocation);

        List<Integer> heightsWhileDragging = onEdt(() -> {
            drag(divider, MouseEvent.MOUSE_PRESSED, 0);
            List<Integer> heights = new ArrayList<>();
            for (int distance : new int[]{20, 40, 60}) {
                drag(divider, MouseEvent.MOUSE_DRAGGED, distance);
                frame.validate();
                heights.add(split.getTopComponent().getHeight());
            }
            drag(divider, MouseEvent.MOUSE_RELEASED, 60);
            frame.validate();
            return heights;
        });

        assertEquals(List.of(sourceHeight, sourceHeight, sourceHeight), heightsWhileDragging);
        assertEquals(location - 60, (int) onEdt(split::getDividerLocation));
        assertEquals(sourceHeight - 60, (int) onEdt(() -> split.getTopComponent().getHeight()));
    }

    @Test
    public void compileUsesThePreferredExtensionOfTheOutputFormatChosenBesideIt() {
        Compiler compiler = mock(Compiler.class);
        FileType hex = new FileType("Intel HEX", "hex");
        FileType prl = new FileType("CP/M Plus page-relocatable RSX", "rsx", "prl");
        when(compiler.getOutputFileTypes()).thenReturn(List.of(hex, new FileType("Raw binary", "bin"), prl));
        when(compiler.getSourceFileTypes()).thenReturn(List.of(new FileType("Assembly source", "asm")));
        when(compiler.outputPath(Path.of("module.asm"), prl)).thenCallRealMethod();
        TabbedEditor editor = spy(editor());
        doReturn(true).when(editor).saveFile();
        doReturn(Optional.of(new File("module.asm"))).when(editor).getCurrentFile();
        EditorPanel panel = panel(editor, new CompilerSession(compiler, null, List.of()));
        JButton compile = findComponent(panel, JButton.class,
                button -> "Save & Compile source file".equals(button.getAccessibleContext().getAccessibleName()));
        JComboBox<?> formats = findComponent(panel, JComboBox.class,
                combo -> "Compiler output format".equals(combo.getAccessibleContext().getAccessibleName()));
        List<Object> initialFormat = onEdt(() -> List.of(formats.getSelectedItem(), formats.getToolTipText()));

        runOnEdt(() -> {
            formats.setSelectedItem(prl);
            compile.doClick(0);
        });

        assertEquals(List.of(hex, "Intel HEX"), initialFormat);
        assertEquals("CP/M Plus page-relocatable RSX", onEdt(formats::getToolTipText));
        verify(compiler, timeout(2000)).compile(Path.of("module.asm"), Optional.of(Path.of("module.rsx")));
    }

    private boolean confirmSaveAfterEditing(Path source, Dialogs.Answer answer) {
        when(dialogs.ask("File is not saved yet. Do you want to save it?", "Confirmation")).thenReturn(answer);
        TabbedEditor editor = editor();
        EditorPanel panel = panel(editor);
        return onEdt(() -> {
            assertTrue(editor.openFile(source));
            findComponent(panel, TextEditorPane.class, pane -> true).setText("edited");
            return panel.confirmSave();
        });
    }

    private List<Boolean> searchBarAndToggle(TabbedEditor editor, JToggleButton find) {
        return onEdt(() -> List.of(editor.searchBar().isVisible(), find.isSelected()));
    }

    private JComboBox<?> zoomCombo(EditorPanel panel) {
        return findComponent(panel, JComboBox.class,
                combo -> "Font zoom".equals(combo.getAccessibleContext().getAccessibleName()));
    }

    private void press(TextEditorPane text, KeyStroke key) {
        runOnEdt(() -> text.getActionMap().get(text.getInputMap().get(key))
                .actionPerformed(new ActionEvent(text, ActionEvent.ACTION_PERFORMED, "")));
    }

    private void enter(JTextField input, String value) {
        runOnEdt(() -> {
            input.setText(value);
            input.postActionEvent();
        });
    }

    private static void drag(BasicSplitPaneDivider divider, int id, int distanceUp) {
        boolean dragging = id == MouseEvent.MOUSE_DRAGGED;
        int modifiers = id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK;
        int button = dragging ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1;
        divider.dispatchEvent(new MouseEvent(divider, id, System.currentTimeMillis() + distanceUp, modifiers,
                divider.getWidth() / 2, divider.getHeight() / 2 - distanceUp, dragging ? 0 : 1, false, button));
    }

    private TabbedEditor editor() {
        return onEdt(() -> new TabbedEditor(dialogs, null));
    }

    private EditorPanel panel(TabbedEditor editor) {
        return panel(editor, new CompilerSession(null, null, List.of()));
    }

    private EditorPanel panel(TabbedEditor editor, CompilerSession compilation) {
        onEdt(RTextArea::new);
        return onEdt(() -> new EditorPanel(dialogs, editor, compilation, mock(EmulationController.class),
                () -> {}, editor::setPosition, new EmuStudioGui()));
    }
}
