/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class TabbedEditorTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private static TabbedEditor editor(Dialogs dialogs, net.emustudio.emulib.plugin.compiler.Compiler compiler,
                                       List<Path> files) {
        TabbedEditor editor = new TabbedEditor(dialogs, compiler);
        files.forEach(file -> assertTrue(editor.openFile(file)));
        return editor;
    }

    @Test
    public void updatesTitleWhileTabHeaderIsAbsent() throws Exception {
        Path file = source("header.asm", "NOP");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(file)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();

        runOnEdt(() -> {
            Component header = tabs.getTabComponentAt(0);
            tabs.setTabComponentAt(0, null);
            try {
                assertTrue(editor.saveFile());
                assertEquals("header.asm", tabs.getTitleAt(0));
            } finally {
                tabs.setTabComponentAt(0, header);
            }
            editor.activeEditor().textPane().append("\nHLT");
        });

        assertEquals("header.asm*", onEdt(() -> tabs.getTitleAt(0)));
        assertEquals("header.asm*", findLabel((Container) onEdt(() -> tabs.getTabComponentAt(0)), "header.asm*").getText());
    }

    @Test
    public void opensFilesInTabsAndRoutesToSelectedTab() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        TabbedEditor editor = onEdt(() -> editor(
                mock(Dialogs.class), null, List.of()));

        assertTrue(onEdt(() -> editor.openFile(first)));
        assertTrue(onEdt(() -> editor.openFile(second)));

        JTabbedPane tabs = (JTabbedPane) editor.getView();
        assertEquals(2, onEdt(tabs::getTabCount).intValue());
        assertEquals("second.asm", onEdt(() -> tabs.getTitleAt(1)));
        assertEquals(second.toAbsolutePath(), editor.getCurrentFile().orElseThrow().toPath());

        runOnEdt(() -> tabs.setSelectedIndex(0));
        assertEquals(first.toAbsolutePath(), editor.getCurrentFile().orElseThrow().toPath());
    }

    @Test
    public void marksDirtyTabsAndPromptsBeforeClose() {
        Dialogs dialogs = mock(Dialogs.class);
        when(dialogs.ask("File is not saved yet. Do you want to save it?", "Confirmation"))
                .thenReturn(Dialogs.Answer.CANCEL, Dialogs.Answer.NO);
        TabbedEditor editor = onEdt(() -> editor(dialogs, null, List.of()));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        TextEditorPane textPane = findComponent(
                (Container) onEdt(tabs::getSelectedComponent), TextEditorPane.class, pane -> true
        );

        runOnEdt(() -> textPane.setText("NOP"));

        assertEquals("Untitled*", onEdt(() -> tabs.getTitleAt(0)));
        assertEquals("Untitled*", findLabel((Container) onEdt(() -> tabs.getTabComponentAt(0)), "Untitled*").getText());
        assertFalse(onEdt(editor::closeCurrent));
        assertEquals(1, onEdt(tabs::getTabCount).intValue());
        assertTrue(onEdt(editor::closeCurrent));
        assertEquals("Untitled", onEdt(() -> tabs.getTitleAt(0)));
        verify(dialogs, times(2)).ask("File is not saved yet. Do you want to save it?", "Confirmation");
    }

    @Test
    public void closeButtonsTargetTheirFileAfterTabIndicesShift() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        Path third = source("third.asm", "RET");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(first, second, third)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        JButton closeFirst = closeButton(tabs, 0);
        JButton closeSecond = closeButton(tabs, 1);

        triggerButton(closeFirst);
        assertEquals(2, onEdt(tabs::getTabCount).intValue());
        assertEquals(third, editor.getCurrentFile().orElseThrow().toPath());
        triggerButton(closeSecond);
        assertEquals("third.asm", onEdt(() -> tabs.getTitleAt(0)));

        triggerButton(closeButton(tabs, 0));
        assertEquals(1, onEdt(tabs::getTabCount).intValue());
        assertEquals("Untitled", onEdt(() -> tabs.getTitleAt(0)));
        assertNotNull(closeButton(tabs, 0));
    }

    @Test
    public void closingDirtyInactiveTabCanBeCanceledOrSaved() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        Dialogs dialogs = mock(Dialogs.class);
        when(dialogs.ask(anyString(), eq("Confirmation"))).thenReturn(Dialogs.Answer.CANCEL, Dialogs.Answer.YES);
        TabbedEditor editor = onEdt(() -> editor(dialogs, null, List.of(first, second)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        runOnEdt(() -> {
            tabs.setSelectedIndex(0);
            editor.activeEditor().textPane().append("\nRET");
            tabs.setSelectedIndex(1);
        });
        JButton close = closeButton(tabs, 0);

        triggerButton(close);
        assertEquals(2, onEdt(tabs::getTabCount).intValue());
        assertEquals(second, editor.getCurrentFile().orElseThrow().toPath());
        assertEquals("NOP", Files.readString(first));
        triggerButton(close);
        assertEquals(1, onEdt(tabs::getTabCount).intValue());
        assertEquals(second, editor.getCurrentFile().orElseThrow().toPath());
        assertEquals("NOP\nRET", Files.readString(first));
    }

    @Test
    public void savesAllChangedFilesAndKeepsTheSelectedTab() throws Exception {
        Path include = source("include.asm", "NOP");
        Path main = source("main.asm", "HLT");
        Dialogs dialogs = mock(Dialogs.class);
        TabbedEditor editor = onEdt(() -> editor(dialogs, null, List.of(include, main)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        runOnEdt(() -> {
            editor.newFile();
            editor.activeEditor().textPane().setText("draft");
            tabs.setSelectedIndex(0);
            editor.activeEditor().textPane().append("\nRET");
            tabs.setSelectedIndex(1);
        });

        assertTrue(onEdt(editor::saveAll));

        assertEquals("NOP\nRET", Files.readString(include));
        assertEquals(List.of("include.asm", "main.asm", "Untitled*"),
                onEdt(() -> List.of(tabs.getTitleAt(0), tabs.getTitleAt(1), tabs.getTitleAt(2))));
        assertEquals(main, editor.getCurrentFile().orElseThrow().toPath());
        verifyNoInteractions(dialogs);
    }

    @Test
    public void closeButtonClosesSplitDocumentAndRestoresOtherTab() throws Exception {
        Path first = source("first.asm", "NOP");
        Path second = source("second.asm", "HLT");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(first, second)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        runOnEdt(() -> editor.split(true));
        triggerButton(closeButton(tabs, 1));
        assertEquals(1, onEdt(tabs::getTabCount).intValue());
        assertEquals(first, editor.getCurrentFile().orElseThrow().toPath());
        assertSame(editor.activeEditor().getView(), onEdt(() -> tabs.getComponentAt(0)));
    }

    @Test
    public void extendedEditMenuPreservesStandardItemsAndUsesSelectedEditor() {
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of()));
        REditor first = editor.activeEditor();
        runOnEdt(() -> {
            first.textPane().setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA);
            first.textPane().setText("first");
            editor.newFile();
            TextEditorPane second = editor.activeEditor().textPane();
            second.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JAVA);
            second.setText("second");
        });
        JMenu menu = onEdt(() -> {
            JMenu edit = new JMenu("Edit");
            edit.add("Undo");
            editor.extendEditingMenu(edit);
            return edit;
        });
        int count = onEdt(menu::getMenuComponentCount);
        runOnEdt(() -> {
            for (int i = 0; i < 2; i++) {
                for (javax.swing.event.MenuListener listener : menu.getMenuListeners()) {
                    listener.menuSelected(new javax.swing.event.MenuEvent(menu));
                }
            }
        });
        assertEquals(count, onEdt(menu::getMenuComponentCount).intValue());
        assertEquals("Undo", onEdt(() -> menu.getItem(0).getText()));
        JMenuItem toggleComment = findComponent(onEdt(menu::getPopupMenu), JMenuItem.class,
                item -> "Toggle comment".equals(item.getText()));
        runOnEdt(() -> toggleComment.doClick(0));
        assertEquals("first", onEdt(() -> first.textPane().getText()));
        assertEquals("//second", onEdt(() -> editor.activeEditor().textPane().getText()));
    }

    @Test
    public void reopeningEditorStartsWithNoFile() throws Exception {
        Path file = source("program.asm", "NOP");
        TabbedEditor first = onEdt(() -> new TabbedEditor(mock(Dialogs.class), null));
        assertTrue(onEdt(() -> first.openFile(file)));
        runOnEdt(() -> first.activeEditor().dispose());

        TabbedEditor reopened = onEdt(() -> new TabbedEditor(mock(Dialogs.class), null));
        JTabbedPane tabs = (JTabbedPane) reopened.getView();

        assertEquals(1, onEdt(tabs::getTabCount).intValue());
        assertEquals("Untitled", onEdt(() -> tabs.getTitleAt(0)));
        assertTrue(reopened.getCurrentFile().isEmpty());
        assertEquals("", onEdt(() -> reopened.activeEditor().textPane().getText()));
    }

    @Test
    public void ctrlClickingIncludeFromSecondTabOpensItInNewTab() throws Exception {
        Path first = source("first.asm", "HLT");
        Path project = temporaryFolder.newFolder("project").toPath();
        Path include = Files.writeString(project.resolve("library.asm"), "NOP");
        Path main = Files.writeString(project.resolve("main.asm"), "library.asm");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class),
                CompilerStub.create(List.of(new Token(TokenType.INCLUDE_PATH, 0, "library.asm"))), List.of(first, main)));
        runOnEdt(() -> editor.setIncludeOpener(editor::openFile));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        assertEquals(1, onEdt(tabs::getSelectedIndex).intValue());
        ctrlClickStart(tabs);

        assertEquals(3, onEdt(tabs::getTabCount).intValue());
        assertEquals("library.asm", onEdt(() -> tabs.getTitleAt(2)));
        assertEquals(include, editor.getCurrentFile().orElseThrow().toPath());
    }

    @Test
    public void ctrlClickingIncludeOpensTheFileWhichTheCompilerFindsInSearchFolders() throws Exception {
        Path project = temporaryFolder.newFolder("project").toPath();
        Path library = temporaryFolder.newFolder("stdlib").toPath();
        Files.createDirectories(project.resolve("src"));
        Files.createDirectories(project.resolve("lib"));
        Files.createDirectories(library.resolve("lib"));
        Path include = Files.writeString(project.resolve("lib/io.inc"), "NOP");
        Files.writeString(library.resolve("lib/io.inc"), "HLT");
        Path main = Files.writeString(project.resolve("src/main.asm"), "lib/io.inc");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class),
                CompilerStub.create(List.of(new Token(TokenType.INCLUDE_PATH, 0, "lib/io.inc"))), List.of(main)));
        runOnEdt(() -> {
            editor.setIncludeOpener(editor::openFile);
            editor.setIncludeSearchFolders(() -> List.of(project, library));
        });
        JTabbedPane tabs = (JTabbedPane) editor.getView();

        ctrlClickStart(tabs);

        assertEquals(include, editor.getCurrentFile().orElseThrow().toPath());
    }

    private void ctrlClickStart(JTabbedPane tabs) throws Exception {
        showInFrame(tabs);
        TextEditorPane textPane = findComponent(
                (Container) onEdt(tabs::getSelectedComponent), TextEditorPane.class, pane -> true
        );
        Rectangle2D location = onEdt(() -> textPane.modelToView2D(0));

        runOnEdt(() -> {
            for (int event : new int[]{MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
                    MouseEvent.MOUSE_CLICKED}) {
                boolean move = event == MouseEvent.MOUSE_MOVED;
                textPane.dispatchEvent(new MouseEvent(textPane, event, System.currentTimeMillis(),
                        InputEvent.CTRL_DOWN_MASK, (int) location.getCenterX() + 2, (int) location.getCenterY(),
                        move ? 0 : 1, false, move ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
            }
        });
    }

    @Test
    public void synchronizingPositionOpensMappedSourceInItsOwnTab() throws Exception {
        Path first = source("a.asm", "nop\nhlt\n");
        Path mapped = source("b.asm", "nop\na😀ret\n");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(first)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();

        assertTrue(onEdt(() -> editor.synchronizePosition(new SourceCodePosition(mapped, 2, 2))));

        assertEquals(2, onEdt(tabs::getTabCount).intValue());
        assertEquals(mapped, onEdt(() -> editor.getCurrentFile().orElseThrow().toPath()));
        assertEquals(new SourceCodePosition(mapped, 2, 2),
                onEdt(() -> editor.currentSourcePosition().orElseThrow()));
    }

    @Test
    public void synchronizedPositionsKeepSplitAndDoNotEmitSourceFeedback() throws Exception {
        Path file = source("split.asm", "nop\ninr a\nhlt\n");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(file)));
        List<SourceCodePosition> selected = new ArrayList<>();
        runOnEdt(() -> {
            editor.setSourcePositionChanged(selected::add);
            editor.split(true);
        });
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        Component split = onEdt(tabs::getSelectedComponent);
        runOnEdt(() -> editor.synchronizePosition(new SourceCodePosition(file, 3, 0)));
        assertSame(split, onEdt(tabs::getSelectedComponent));
        assertTrue(selected.isEmpty());
        assertEquals(3, onEdt(() -> editor.currentSourcePosition().orElseThrow().getLine()).intValue());
    }

    @Test
    public void splitFocusAndDebuggerFollowingKeepTheSearchTargetOnTheActivePane() throws Exception {
        Path file = source("panes.asm", "nop\ninr a\nhlt\n");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(file)));
        runOnEdt(() -> editor.split(true));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        JSplitPane split = onEdt(() -> (JSplitPane) tabs.getSelectedComponent());
        TextEditorPane right = findComponent((Container) split.getRightComponent(), TextEditorPane.class, pane -> true);
        findLabel((Container) split.getLeftComponent(), "Left — panes.asm — Active");
        runOnEdt(() -> {
            for (java.awt.event.FocusListener listener : right.getFocusListeners())
                if (listener.getClass().getEnclosingClass() == TabbedEditor.class)
                    listener.focusGained(new FocusEvent(right, FocusEvent.FOCUS_GAINED));
        });
        findLabel((Container) split.getRightComponent(), "Right — panes.asm — Active");
        InlineSearchBar search = onEdt(editor::searchBar);
        runOnEdt(() -> {
            search.find.setText("inr");
            search.next(true);
        });
        assertEquals("inr", onEdt(right::getSelectedText));
        List<SourceCodePosition> notifications = new ArrayList<>();
        runOnEdt(() -> {
            editor.setSourcePositionChanged(notifications::add);
            editor.synchronizePosition(new SourceCodePosition(file, 3, 0));
        });
        assertSame(split, onEdt(tabs::getSelectedComponent));
        assertEquals(2, onEdt(() -> right.getLineOfOffset(right.getCaretPosition())).intValue());
        assertTrue(notifications.isEmpty());
        runOnEdt(editor::unsplit);
    }

    @Test
    public void switchingTabsPreservesExistingSplit() throws Exception {
        Path splitFile = source("split.asm", "nop\n"), otherFile = source("other.asm", "hlt\n");
        TabbedEditor editor = onEdt(() -> editor(mock(Dialogs.class), null, List.of(splitFile, otherFile)));
        JTabbedPane tabs = (JTabbedPane) editor.getView();
        runOnEdt(() -> {
            tabs.setSelectedIndex(0);
            editor.split(true);
        });
        Component split = onEdt(tabs::getSelectedComponent);
        runOnEdt(() -> tabs.setSelectedIndex(1));
        assertEquals(otherFile, onEdt(() -> editor.getCurrentFile().orElseThrow().toPath()));
        runOnEdt(() -> tabs.setSelectedIndex(0));
        assertSame(split, onEdt(tabs::getSelectedComponent));
    }

    private Path source(String name, String text) throws Exception {
        Path file = temporaryFolder.newFile(name).toPath().toAbsolutePath();
        return Files.writeString(file, text);
    }

    private JButton closeButton(JTabbedPane tabs, int index) {
        Container header = (Container) onEdt(() -> tabs.getTabComponentAt(index));
        String name = onEdt(() -> "Close " + tabs.getTitleAt(index));
        return findComponent(header, JButton.class, button -> name.equals(button.getAccessibleContext().getAccessibleName()));
    }
}
