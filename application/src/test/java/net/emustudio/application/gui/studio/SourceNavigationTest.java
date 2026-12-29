/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.emulib.application.annotations.Annotations.Kind.SOURCE;
import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

public class SourceNavigationTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final AnnotationStore annotations = new AnnotationStore();
    private final Annotations compiler = annotations.forPlugin(1);
    private final List<Integer> shown = new ArrayList<>();
    private Path file;
    private TabbedEditor editor;
    private TextEditorPane text;
    private SourceNavigation navigation;

    @Before
    public void setUp() throws Exception {
        file = Files.writeString(folder.newFile("program.asm").toPath(), "nop\n\nhlt\nret\n");
        editor = onEdt(() -> new TabbedEditor(mock(Dialogs.class), null));
        navigation = onEdt(() -> new SourceNavigation(editor, annotations, shown::add));
        runOnEdt(() -> editor.openFile(file));
        text = findComponent((Container) editor.getView(), TextEditorPane.class, pane -> true);
        compiler.add(10, 11, SOURCE, "", new SourceCodePosition(file, 1, 0));
        compiler.add(12, 13, SOURCE, "", new SourceCodePosition(file, 3, 0));
        compiler.add(11, 12, SOURCE, "", new SourceCodePosition(file, 3, 0));
        runOnEdt(() -> {
        }); // annotation changes are delivered later
        shown.clear();
    }

    @Test
    public void testCaretSelectsTheLowestAddressOfItsLine() {
        moveCaret(3);
        moveCaret(2); // no code there
        moveCaret(1);

        assertEquals(List.of(11, 10), shown);
    }

    @Test
    public void testAddressMovesTheCaretWithoutSelectingAnotherAddress() {
        runOnEdt(() -> navigation.locationSelected(12));

        assertEquals(3, line());
        assertEquals(List.of(), shown);
    }

    @Test
    public void testChangedFileIsNotFollowed() {
        runOnEdt(() -> text.insert("\n", 0));
        shown.clear();
        runOnEdt(() -> text.setCaretPosition(0));

        moveCaret(3);
        runOnEdt(() -> navigation.locationSelected(10));

        assertEquals(List.of(), shown);
        assertEquals(3, line());
    }

    @Test
    public void testAddressesOfNewCompilationAreUsed() {
        moveCaret(3);
        compiler.removeAll();
        compiler.add(100, 101, SOURCE, "", new SourceCodePosition(file, 4, 0));
        runOnEdt(() -> {
        });
        moveCaret(1);
        moveCaret(4);

        assertEquals(List.of(11, 100), shown);
    }

    private void moveCaret(int line) {
        runOnEdt(() -> editor.setPosition(line, 0));
        runOnEdt(() -> {
        });
    }

    private int line() {
        return onEdt(() -> text.getLineOfOffset(text.getCaretPosition())) + 1;
    }
}
