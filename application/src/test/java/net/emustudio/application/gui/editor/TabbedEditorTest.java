/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TabbedEditorTest extends AbstractSwingTest {
    private static final String SAVE_QUESTION = "File is not saved yet. Do you want to save it?";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Dialogs dialogs = mock(Dialogs.class);

    @Test
    public void opensFilesInTabsAndRoutesToSelectedTab() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        TabbedEditor editor = workspace();

        boolean opened = onEdt(() -> editor.openFile(first) && editor.openFile(second));
        Path openedLast = currentFile(editor);
        runOnEdt(() -> tabs(editor).setSelectedIndex(0));

        assertTrue(opened);
        assertEquals(List.of("first.asm", "second.asm"), titles(editor));
        assertEquals(second, openedLast);
        assertEquals(first, currentFile(editor));
    }

    @Test
    public void newEditorDoesNotReopenFilesOfPreviousOne() throws Exception {
        TabbedEditor previous = workspace(source("program.asm", "NOP"));
        runOnEdt(() -> previous.activeEditor().dispose());

        TabbedEditor reopened = workspace();

        assertEquals(List.of("Untitled"), titles(reopened));
        assertTrue(reopened.getCurrentFile().isEmpty());
        assertEquals("", onEdt(reopened.activeEditor().textPane()::getText));
    }

    @Test
    public void tabTitleMarksUnsavedChangesEvenAfterHeaderWasMissing() throws Exception {
        TabbedEditor editor = workspace(source("header.asm", "NOP"));
        JTabbedPane tabs = tabs(editor);
        Component header = onEdt(() -> tabs.getTabComponentAt(0));

        String titleSavedWithoutHeader = onEdt(() -> {
            tabs.setTabComponentAt(0, null);
            editor.saveFile();
            return tabs.getTitleAt(0);
        });
        runOnEdt(() -> {
            tabs.setTabComponentAt(0, header);
            editor.activeEditor().textPane().append("\nHLT");
        });

        assertEquals("header.asm", titleSavedWithoutHeader);
        assertEquals(List.of("header.asm*"), titles(editor));
        assertEquals("header.asm*", headerTitle(editor, 0));
    }

    @Test
    public void closingDirtyTabAsksAndCancelKeepsIt() {
        when(dialogs.ask(SAVE_QUESTION, "Confirmation")).thenReturn(Dialogs.Answer.CANCEL, Dialogs.Answer.NO);
        TabbedEditor editor = workspace();
        runOnEdt(() -> editor.activeEditor().textPane().setText("NOP"));
        String dirtyHeader = headerTitle(editor, 0);

        boolean closedOnCancel = onEdt(editor::closeCurrent);
        List<String> afterCancel = titles(editor);
        boolean closedOnNo = onEdt(editor::closeCurrent);

        assertEquals("Untitled*", dirtyHeader);
        assertFalse(closedOnCancel);
        assertEquals(List.of("Untitled*"), afterCancel);
        assertTrue(closedOnNo);
        assertEquals(List.of("Untitled"), titles(editor));
    }

    @Test
    public void closingDirtyInactiveTabCanBeCancelledOrSaved() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        when(dialogs.ask(SAVE_QUESTION, "Confirmation")).thenReturn(Dialogs.Answer.CANCEL, Dialogs.Answer.YES);
        TabbedEditor editor = workspace(first, second);
        runOnEdt(() -> {
            tabs(editor).setSelectedIndex(0);
            editor.activeEditor().textPane().append("\nRET");
            tabs(editor).setSelectedIndex(1);
        });
        JButton closeFirst = closeButton(editor, 0);

        triggerButton(closeFirst);
        List<String> afterCancel = titles(editor);
        String firstOnDiskAfterCancel = Files.readString(first);
        triggerButton(closeFirst);

        assertEquals(List.of("first.asm*", "second.asm"), afterCancel);
        assertEquals("NOP", firstOnDiskAfterCancel);
        assertEquals(List.of("second.asm"), titles(editor));
        assertEquals(second, currentFile(editor));
        assertEquals("NOP\nRET", Files.readString(first));
    }

    @Test
    public void closeButtonsTargetTheirFileAfterTabIndicesShift() throws Exception {
        Path third = source("third.asm", "RET");
        TabbedEditor editor = workspace(source("first.asm", "NOP"), source("second.asm", "HLT"), third);
        JButton closeFirst = closeButton(editor, 0);
        JButton closeSecond = closeButton(editor, 1);

        triggerButton(closeFirst);
        Path currentAfterFirstClose = currentFile(editor);
        triggerButton(closeSecond);
        List<String> remaining = titles(editor);
        triggerButton(closeButton(editor, 0));

        assertEquals(third, currentAfterFirstClose);
        assertEquals(List.of("third.asm"), remaining);
        assertEquals(List.of("Untitled"), titles(editor));
        assertNotNull(closeButton(editor, 0));
    }

    @Test
    public void extendedEditMenuKeepsStandardItemsAndTargetsSelectedEditor() {
        TabbedEditor editor = workspace();
        REditor first = editor.activeEditor();
        runOnEdt(() -> {
            setJavaText(first, "first");
            editor.newFile();
            setJavaText(editor.activeEditor(), "second");
        });
        JMenu menu = onEdt(() -> {
            JMenu edit = new JMenu("Edit");
            edit.add("Undo");
            editor.extendEditingMenu(edit);
            return edit;
        });
        int itemCount = onEdt(menu::getMenuComponentCount);
        JMenuItem toggleComment = findComponent(onEdt(menu::getPopupMenu), JMenuItem.class,
                item -> "Toggle comment".equals(item.getText()));

        runOnEdt(() -> {
            openMenu(menu);
            openMenu(menu);
            toggleComment.doClick(0);
        });

        assertEquals(itemCount, onEdt(menu::getMenuComponentCount).intValue());
        assertEquals("Undo", onEdt(() -> menu.getItem(0).getText()));
        assertEquals("first", onEdt(first.textPane()::getText));
        assertEquals("//second", onEdt(editor.activeEditor().textPane()::getText));
    }

    @Test
    public void ctrlClickingIncludeInSecondTabOpensItInNewTab() throws Exception {
        Path project = folder.newFolder("project").toPath();
        Path library = Files.writeString(project.resolve("library.asm"), "NOP");
        Path main = Files.writeString(project.resolve("main.asm"), "include \"library.asm\"");
        TabbedEditor editor = workspace(source("first.asm", "HLT"), main);
        showInFrame(tabs(editor));
        TextEditorPane mainPane = onEdt(() -> editor.activeEditor().textPane());

        ctrlClick(mainPane, "include \"".length());

        assertEquals(List.of("first.asm", "main.asm", "library.asm"), titles(editor));
        assertEquals(library, currentFile(editor));
    }

    @Test
    public void synchronizingPositionOpensMappedSourceInItsOwnTab() throws Exception {
        Path mapped = source("b.asm", "nop\na😀ret\n");
        TabbedEditor editor = workspace(source("a.asm", "nop\nhlt\n"));

        boolean synced = onEdt(() -> editor.synchronizePosition(SourceCodePosition.of(2, 2, mapped.toString())));

        assertTrue(synced);
        assertEquals(List.of("a.asm", "b.asm"), titles(editor));
        assertEquals(mapped, currentFile(editor));
        assertEquals(SourceCodePosition.of(2, 2, mapped.toString()), onEdt(() -> editor.currentSourcePosition().orElseThrow()));
    }

    @Test
    public void focusedSplitPaneReceivesSearchAndDebuggerPositionWithoutFeedback() throws Exception {
        Path file = source("panes.asm", "nop\ninr a\nhlt\n");
        TabbedEditor editor = workspace(file);
        runOnEdt(() -> editor.split(true));
        JSplitPane split = selectedSplit(editor);
        TextEditorPane right = paneIn(split.getRightComponent());
        List<SourceCodePosition> notifications = new ArrayList<>();
        findLabel((Container) split.getLeftComponent(), "Left — panes.asm — Active");

        runOnEdt(() -> focus(right));
        String found = onEdt(() -> {
            editor.searchBar().find.setText("inr");
            editor.searchBar().next(true);
            return right.getSelectedText();
        });
        runOnEdt(() -> {
            editor.setSourcePositionChanged(notifications::add);
            editor.synchronizePosition(SourceCodePosition.of(3, 0, file.toString()));
        });

        findLabel((Container) split.getRightComponent(), "Right — panes.asm — Active");
        assertEquals("inr", found);
        assertSame(split, onEdt(tabs(editor)::getSelectedComponent));
        assertEquals(2, onEdt(() -> right.getLineOfOffset(right.getCaretPosition())).intValue());
        assertEquals(3, onEdt(() -> editor.currentSourcePosition().orElseThrow().line).intValue());
        assertEquals(List.of(), notifications);
    }

    @Test
    public void sameFileSplitSharesDocumentAndCompilerHighlighting() throws Exception {
        TabbedEditor editor = workspace(reservedNop(), source("generic.asm", "nop"));
        REditor original = editor.activeEditor();

        runOnEdt(() -> editor.split(true));
        JSplitPane split = selectedSplit(editor);
        TextEditorPane mirror = paneIn(split.getRightComponent());
        runOnEdt(() -> mirror.append(" edited"));

        assertEquals(1, onEdt(tabs(editor)::getTabCount).intValue());
        assertTrue(onEdt(() -> split.getLeftComponent().isVisible() && split.getRightComponent().isVisible()));
        assertEquals("nop edited", onEdt(original.textPane()::getText));
        assertEquals(TokenTypes.RESERVED_WORD, firstTokenType(mirror));
    }

    @Test
    public void unsplittingKeepsOneTabWithHighlightingAndMultipleCarets() throws Exception {
        TabbedEditor editor = workspace(reservedNop(), source("generic.asm", "nop"));
        REditor original = editor.activeEditor();
        runOnEdt(() -> editor.split(true));

        runOnEdt(editor::unsplit);
        int tokenType = firstTokenType(original.textPane());
        runOnEdt(() -> {
            original.commands().selections().set(List.of(new MultipleSelection.Range(0, 0), new MultipleSelection.Range(3, 3)));
            original.textPane().replaceSelection("!");
        });

        assertEquals(1, onEdt(tabs(editor)::getTabCount).intValue());
        assertEquals(TokenTypes.RESERVED_WORD, tokenType);
        assertEquals("!nop!", onEdt(original.textPane()::getText));
    }

    @Test
    public void differentFilesSplitSideBySideAndTheirTabsRemainUsable() {
        TabbedEditor editor = workspace();
        runOnEdt(() -> {
            editor.activeEditor().textPane().setText("first");
            editor.newFile();
            editor.activeEditor().textPane().setText("second");
        });
        JFrame frame = showInFrame(tabs(editor));
        runOnEdt(() -> {
            frame.setSize(1000, 600);
            frame.setVisible(true);
        });

        SwingUtilities.invokeLater(() -> editor.split(false));
        triggerButton(findButton(waitForWindow(JDialog.class, dialog -> "Split editor".equals(dialog.getTitle())), "OK"));
        JSplitPane split = selectedSplit(editor);
        boolean bothVisible = onEdt(() -> split.getLeftComponent().isVisible() && split.getRightComponent().isVisible());
        int tabsWhileSplit = onEdt(tabs(editor)::getTabCount);
        runOnEdt(() -> {
            tabs(editor).setSelectedIndex(0);
            editor.unsplit();
        });

        assertTrue(bothVisible);
        assertEquals(2, tabsWhileSplit);
        assertEquals("first", onEdt(editor.activeEditor().textPane()::getText));
        assertEquals(0, onEdt(tabs(editor)::getSelectedIndex).intValue());
    }

    @Test
    public void switchingTabsPreservesExistingSplit() throws Exception {
        Path other = source("other.asm", "hlt\n");
        TabbedEditor editor = workspace(source("split.asm", "nop\n"), other);
        runOnEdt(() -> {
            tabs(editor).setSelectedIndex(0);
            editor.split(true);
        });
        Component split = onEdt(tabs(editor)::getSelectedComponent);

        runOnEdt(() -> tabs(editor).setSelectedIndex(1));
        Path otherTabFile = currentFile(editor);
        runOnEdt(() -> tabs(editor).setSelectedIndex(0));

        assertEquals(other, otherTabFile);
        assertSame(split, onEdt(tabs(editor)::getSelectedComponent));
    }

    @Test
    public void closingSplitDocumentRestoresTheOtherTab() throws Exception {
        Path first = source("first.asm", "NOP");
        TabbedEditor editor = workspace(first, source("second.asm", "HLT"));
        runOnEdt(() -> editor.split(true));

        triggerButton(closeButton(editor, 1));

        assertEquals(List.of("first.asm"), titles(editor));
        assertEquals(first, currentFile(editor));
        assertSame(editor.activeEditor().getView(), onEdt(() -> tabs(editor).getComponentAt(0)));
    }

    @Test
    public void findNextAndPreviousUseInlineQueryAndWrap() {
        TabbedEditor editor = workspace();
        runOnEdt(() -> {
            editor.activeEditor().textPane().setText("one two one");
            editor.searchBar().find.setText("one");
        });

        boolean found = onEdt(() -> editor.findNext().orElseThrow());
        int wrappedToFirst = selectionStart(editor);
        onEdt(editor::findNext);
        int next = selectionStart(editor);
        onEdt(editor::findPrevious);
        int previous = selectionStart(editor);

        assertTrue(found);
        assertEquals(List.of(0, 8, 0), List.of(wrappedToFirst, next, previous));
    }

    @Test
    public void searchAndReplaceUseSelectionOrWholeDocumentOfActiveView() {
        TabbedEditor editor = workspace();
        InlineSearchBar bar = onEdt(editor::searchBar);
        TextEditorPane first = onEdt(() -> editor.activeEditor().textPane());
        runOnEdt(() -> {
            first.setText("one one one");
            first.select(4, 11);
            bar.showReplace();
            bar.find.setText("one");
            bar.replace.setText("two");
            editor.newFile();
            editor.activeEditor().textPane().setText("one one one");
            editor.activeEditor().textPane().setCaretPosition(0);
        });
        TextEditorPane second = onEdt(() -> editor.activeEditor().textPane());

        runOnEdt(bar::replaceAll);
        String untouchedFirst = onEdt(first::getText);
        runOnEdt(() -> {
            tabs(editor).setSelectedIndex(0);
            bar.replaceAll();
        });

        assertEquals("two two two", onEdt(second::getText));
        assertEquals("one one one", untouchedFirst);
        assertEquals("one two two", onEdt(first::getText));
    }

    @Test
    public void replaceAllCountSurvivesQueuedEditorRefresh() {
        String source = "alpha ALPHA alphabet\nalpha alpha\nalpha";
        TabbedEditor editor = workspace();
        InlineSearchBar bar = onEdt(editor::searchBar);
        TextEditorPane pane = onEdt(() -> editor.activeEditor().textPane());
        runOnEdt(() -> {
            pane.setText(source);
            pane.select(source.indexOf('\n') + 1, source.lastIndexOf('\n'));
            bar.showReplace();
            bar.find.setText("alpha");
            bar.replace.setText("beta");
        });
        JLabel count = findLabel(bar, "2 results");

        triggerButton(findButtonByTooltip(bar, "Replace All"));
        String countAfterReplace = onEdt(count::getText);
        String replaced = onEdt(pane::getText);
        runOnEdt(() -> bar.find.setText("beta"));
        String countOfReplacements = onEdt(count::getText);
        runOnEdt(pane::undoLastAction);

        assertEquals("2 replaced", countAfterReplace);
        assertEquals("alpha ALPHA alphabet\nbeta beta\nalpha", replaced);
        assertEquals("2 results", countOfReplacements);
        assertEquals(source, onEdt(pane::getText));
    }

    private TabbedEditor workspace(Path... files) {
        return workspace(null, files);
    }

    private TabbedEditor workspace(Compiler compiler, Path... files) {
        return onEdt(() -> {
            TabbedEditor editor = new TabbedEditor(dialogs, compiler);
            for (Path file : files) {
                assertTrue(editor.openFile(file));
            }
            return editor;
        });
    }

    private static Compiler reservedNop() {
        return new CompilerStub(new ScriptedLexer(new Token(Token.RESERVED, 0, "nop")));
    }

    private Path source(String name, String text) throws Exception {
        return Files.writeString(folder.newFile(name).toPath().toAbsolutePath(), text);
    }

    private static JTabbedPane tabs(TabbedEditor editor) {
        return (JTabbedPane) editor.getView();
    }

    private List<String> titles(TabbedEditor editor) {
        JTabbedPane tabs = tabs(editor);
        return onEdt(() -> IntStream.range(0, tabs.getTabCount()).mapToObj(tabs::getTitleAt).collect(Collectors.toList()));
    }

    private String headerTitle(TabbedEditor editor, int index) {
        Container header = (Container) onEdt(() -> tabs(editor).getTabComponentAt(index));
        return onEdt(findComponent(header, JLabel.class, any -> true)::getText);
    }

    private Path currentFile(TabbedEditor editor) {
        return onEdt(() -> editor.getCurrentFile().orElseThrow().toPath());
    }

    private int selectionStart(TabbedEditor editor) {
        return onEdt(() -> editor.activeEditor().textPane().getSelectionStart());
    }

    private JSplitPane selectedSplit(TabbedEditor editor) {
        return onEdt(() -> (JSplitPane) tabs(editor).getSelectedComponent());
    }

    private TextEditorPane paneIn(Component side) {
        return findComponent((Container) side, TextEditorPane.class, any -> true);
    }

    private int firstTokenType(TextEditorPane pane) {
        return onEdt(() -> pane.getTokenListForLine(0).getType());
    }

    private JButton closeButton(TabbedEditor editor, int index) {
        Container header = (Container) onEdt(() -> tabs(editor).getTabComponentAt(index));
        String name = "Close " + titles(editor).get(index);
        return findComponent(header, JButton.class, button -> name.equals(button.getAccessibleContext().getAccessibleName()));
    }

    private static void setJavaText(REditor editor, String text) {
        editor.textPane().setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA);
        editor.textPane().setText(text);
    }

    private static void openMenu(JMenu menu) {
        for (MenuListener listener : menu.getMenuListeners()) {
            listener.menuSelected(new MenuEvent(menu));
        }
    }

    private static void focus(TextEditorPane pane) {
        for (FocusListener listener : pane.getFocusListeners()) {
            if (listener.getClass().getEnclosingClass() == TabbedEditor.class) {
                listener.focusGained(new FocusEvent(pane, FocusEvent.FOCUS_GAINED));
            }
        }
    }

    private void ctrlClick(TextEditorPane pane, int offset) {
        Rectangle2D location = onEdt(() -> pane.modelToView2D(offset));
        runOnEdt(() -> pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                InputEvent.CTRL_DOWN_MASK, (int) location.getCenterX(), (int) location.getCenterY(), 1, false, MouseEvent.BUTTON1)));
    }
}
