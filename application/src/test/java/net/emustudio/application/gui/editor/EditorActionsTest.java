/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Test;

import javax.swing.Action;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class EditorActionsTest {
    private final TabbedEditor tabs = mock(TabbedEditor.class);
    private final Editor editor = mock(Editor.class);
    private final Dialogs dialogs = mock(Dialogs.class);
    private final Action findBar = mock(Action.class);
    private final ActionEvent shortcut = new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "F3");
    private final List<String> effects = new ArrayList<>();

    @Test
    public void findNextAndPreviousReportOnlyMissedMatches() {
        when(tabs.findNext()).thenReturn(Optional.of(true), Optional.of(false));
        when(tabs.findPrevious()).thenReturn(Optional.of(true), Optional.of(false));
        Action next = EditorActions.findNext(tabs, dialogs, findBar);
        Action previous = EditorActions.findPrevious(tabs, dialogs, findBar);

        for (int attempt = 0; attempt < 2; attempt++) {
            next.actionPerformed(shortcut);
            previous.actionPerformed(shortcut);
        }

        verify(dialogs).showInfo("Text was not found", "Find next");
        verify(dialogs).showInfo("Text was not found", "Find previous");
        verifyNoInteractions(findBar);
    }

    @Test
    public void findNextAndPreviousOpenFindBarWhenThereIsNoQuery() {
        when(tabs.findNext()).thenReturn(Optional.empty());
        when(tabs.findPrevious()).thenReturn(Optional.empty());

        EditorActions.findNext(tabs, dialogs, findBar).actionPerformed(shortcut);
        EditorActions.findPrevious(tabs, dialogs, findBar).actionPerformed(shortcut);

        verify(findBar, times(2)).actionPerformed(shortcut);
        verifyNoInteractions(dialogs);
    }

    @Test
    public void newFileClearsOutputAndUpdatesTitle() {
        Action newFile = EditorActions.newFile(editor, effect("output cleared"), effect("title updated"));

        newFile.actionPerformed(null);

        verify(editor).newFile();
        assertEquals(List.of("output cleared", "title updated"), effects);
    }

    @Test
    public void openFileResetsOutputOnlyWhenFileOpens() {
        when(editor.openFile()).thenReturn(false, true);
        Action openFile = EditorActions.openFile(editor, effect("output cleared"), effect("title updated"));

        openFile.actionPerformed(null);
        openFile.actionPerformed(null);

        assertEquals(List.of("output cleared", "title updated"), effects);
    }

    @Test
    public void saveAndSaveAsUpdateTitleOnlyAfterSuccessfulSave() {
        when(editor.saveFile()).thenReturn(false, true);
        when(editor.saveFileAs()).thenReturn(false, true);
        Action save = EditorActions.saveFile(editor, effect("title updated after save"));
        Action saveAs = EditorActions.saveFileAs(editor, effect("title updated after save as"));

        for (int attempt = 0; attempt < 2; attempt++) {
            save.actionPerformed(null);
            saveAs.actionPerformed(null);
        }

        assertEquals(List.of("title updated after save", "title updated after save as"), effects);
    }

    private Runnable effect(String name) {
        return () -> effects.add(name);
    }
}
