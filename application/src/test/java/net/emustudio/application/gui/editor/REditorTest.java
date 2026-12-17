/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.Compiler.IncludeReference;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JFrame;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Highlighter;
import java.awt.Cursor;
import java.awt.KeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Rectangle2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class REditorTest extends AbstractSwingTest {
    private static final Path WORKING_DIRECTORY = Path.of(System.getProperty("user.dir"));
    private static final List<FileType> SOURCE_TYPES = List.of(new FileType("Assembly", "asm"), new FileType("Include", "inc"));
    private static final List<FileType> OPEN_FILTERS = List.of(new FileType("All source files", "asm", "inc"));

    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    private final Dialogs dialogs = mock(Dialogs.class);
    private final Compiler assembler = new CompilerStub(new ScriptedLexer(), SOURCE_TYPES);

    @Test
    public void mouseWheelScrollsAfterSwitchingToDarkTheme() {
        LookAndFeel original = onEdt(UIManager::getLookAndFeel);
        try {
            runOnEdt(FlatLightLaf::setup);
            REditor editor = editor(null);
            RTextScrollPane scroll = (RTextScrollPane) editor.getView();
            JFrame frame = showInFrame(scroll);
            runOnEdt(() -> {
                editor.textPane().setText("NOP\n".repeat(100));
                editor.textPane().setCaretPosition(0);
                frame.setSize(420, 220);
                frame.validate();
                FlatDarkLaf.setup();
                SwingUtilities.updateComponentTreeUI(frame);
            });

            wheel(editor, 0, 5);

            assertTrue(onEdt(() -> scroll.getViewport().getViewPosition().y > 0));
        } finally {
            runOnEdt(() -> setLookAndFeel(original));
        }
    }

    @Test
    public void ctrlMouseWheelZoomsButPlainWheelDoesNot() {
        REditor editor = editor(null);
        float originalSize = onEdt(editor::getFontSize);

        wheel(editor, InputEvent.CTRL_DOWN_MASK, -1);
        float zoomedIn = onEdt(editor::getFontSize);
        wheel(editor, InputEvent.CTRL_DOWN_MASK, 1);
        float zoomedOut = onEdt(editor::getFontSize);
        wheel(editor, InputEvent.CTRL_DOWN_MASK, 0);
        wheel(editor, 0, 1);

        assertEquals(originalSize + 1, zoomedIn, 0.01f);
        assertEquals(originalSize, zoomedOut, 0.01f);
        assertEquals(originalSize, onEdt(editor::getFontSize), 0.01f);
    }

    @Test
    public void trailingTabsReachTheNextTabStopAtAnyFontSize() {
        Map<String, Float> expectedWidths = Map.of("", 0f, "\t", 64f, "\t\t", 128f, ";X\t", 64f);

        expectedWidths.forEach((line, expectedWidth) -> {
            Compiler commentLexer = new CompilerStub(new ScriptedLexer(new Token(Token.COMMENT, 0, line)));
            for (Compiler compiler : Arrays.asList(null, commentLexer)) {
                REditor editor = editor(compiler);
                runOnEdt(() -> editor.textPane().setText(line));
                showInFrame(editor.getView());

                for (float fontSize : new float[]{14, 20}) {
                    String scenario = "'" + line + "' at " + fontSize + (compiler == null ? " pt" : " pt with compiler");
                    assertEquals(scenario, expectedWidth, firstLineWidth(editor, fontSize), 0.01f);
                }
            }
        });
    }

    @Test
    public void newFileIsSavedAsInWorkingDirectoryThenInPlace() throws Exception {
        Path output = files.getRoot().toPath().resolve("program.asm");
        when(dialogs.chooseFile("Save file", "Save", WORKING_DIRECTORY, true, SOURCE_TYPES)).thenReturn(Optional.of(output));
        REditor editor = editor(assembler);

        runOnEdt(() -> editor.textPane().setText("first"));
        boolean savedAs = onEdt(editor::saveFile);
        runOnEdt(() -> editor.textPane().setText("second"));
        boolean savedInPlace = onEdt(editor::saveFile);

        assertTrue(savedAs && savedInPlace);
        assertEquals("second", Files.readString(output));
        assertEquals(output.toFile(), onEdt(editor::getCurrentFile).orElseThrow());
        assertFalse(onEdt(editor::isDirty));
        verify(dialogs).chooseFile(anyString(), anyString(), any(), anyBoolean(), anyList());
    }

    @Test
    public void fileDialogsStartInCurrentFileDirectoryWithCompilerFileTypes() throws Exception {
        Path directory = files.getRoot().toPath();
        Path current = Files.writeString(directory.resolve("current.asm"), "current");
        Path target = Files.writeString(directory.resolve("target.asm"), "target");
        Path copy = directory.resolve("copy.asm");
        when(dialogs.chooseFile("Open a file", "Open", directory, false, OPEN_FILTERS)).thenReturn(Optional.of(target));
        when(dialogs.chooseFile("Save file", "Save", directory, true, SOURCE_TYPES)).thenReturn(Optional.of(copy));
        REditor editor = editor(assembler);
        assertTrue(onEdt(() -> editor.openFile(current)));

        boolean opened = onEdt(editor::openFile);
        boolean saved = onEdt(editor::saveFileAs);

        assertTrue(opened && saved);
        assertEquals("target", Files.readString(copy));
        assertEquals(copy.toFile(), onEdt(editor::getCurrentFile).orElseThrow());
    }

    @Test
    public void cancelledFileDialogsReportNothingDoneAndOpenWithoutFiltersWhenNoCompiler() {
        when(dialogs.chooseFile(anyString(), anyString(), any(), anyBoolean(), anyList())).thenReturn(Optional.empty());
        REditor editor = editor(null);

        boolean saved = onEdt(editor::saveFileAs);
        boolean opened = onEdt(editor::openFile);

        assertFalse(saved || opened);
        verify(dialogs).chooseFile("Open a file", "Open", WORKING_DIRECTORY, false, List.of());
    }

    @Test
    public void unreadableFileShowsErrorAndNewFileClearsEditor() throws Exception {
        Path directory = files.newFolder("not-a-file").toPath();
        REditor editor = editor(null);
        runOnEdt(() -> editor.textPane().setText("dirty"));

        boolean opened = onEdt(() -> editor.openFile(directory));
        runOnEdt(editor::newFile);

        assertFalse(opened);
        verify(dialogs).showError("Could not open file: " + directory + ". Please see log file for details.", "Error");
        assertEquals("", onEdt(editor.textPane()::getText));
        assertFalse(onEdt(editor::isDirty));
        assertTrue(onEdt(editor::getCurrentFile).isEmpty());
    }

    @Test
    public void setPositionPlacesCaretAtCodePointColumnClampedToLine() {
        REditor editor = editor(null);
        runOnEdt(() -> editor.textPane().setText("alpha\na😀b"));

        assertEquals(9, caretAfterSetPosition(editor, 2, 2));
        assertEquals(6, caretAfterSetPosition(editor, 2, -1));
        assertEquals(5, caretAfterSetPosition(editor, 1, 99));
    }

    @Test
    public void setPositionIgnoresLinesOutsideDocument() {
        REditor editor = editor(null);
        runOnEdt(() -> editor.textPane().setText("alpha\nbeta"));
        caretAfterSetPosition(editor, 1, 3);

        assertEquals(3, caretAfterSetPosition(editor, -1, 0));
        assertEquals(3, caretAfterSetPosition(editor, 99, 0));
    }

    @Test
    public void ctrlClickOpensIncludeRelativeToCurrentFile() throws Exception {
        Path include = Files.writeString(files.getRoot().toPath().resolve("library.asm"), "NOP");
        Path source = Files.writeString(files.getRoot().toPath().resolve("main.asm"), "include \"library.asm\"");
        REditor editor = editor(null);
        AtomicReference<Path> opened = openedFiles(editor);
        assertTrue(onEdt(() -> editor.openFile(source)));

        runOnEdt(() -> editor.openIncludeAt("include \"".length()));

        assertEquals(include, opened.get());
    }

    @Test
    public void ctrlClickOpensCompilerResolvedIncludeOfCurrentText() throws Exception {
        Path include = Files.writeString(files.newFolder("include").toPath().resolve("library.inc"), "NOP");
        Path source = Files.writeString(files.getRoot().toPath().resolve("main.asm"), "nop");
        String edited = "include 'include\\library.inc'";
        int pathStart = "include '".length();
        Compiler compiler = mock(Compiler.class);
        when(compiler.createLexer()).thenAnswer(invocation -> new ScriptedLexer());
        when(compiler.findIncludes(source, edited))
                .thenReturn(List.of(new IncludeReference(pathStart, pathStart + "include\\library.inc".length(), include)));
        REditor editor = editor(compiler);
        AtomicReference<Path> opened = openedFiles(editor);
        assertTrue(onEdt(() -> editor.openFile(source)));

        runOnEdt(() -> editor.openIncludeAt(pathStart));
        Path openedBeforeEdit = opened.get();
        runOnEdt(() -> {
            editor.textPane().setText(edited);
            editor.openIncludeAt(pathStart);
        });

        assertNull(openedBeforeEdit);
        assertEquals(include, opened.get());
    }

    @Test
    public void ctrlClickOnMissingIncludeExplainsInTooltip() throws Exception {
        Path source = Files.writeString(files.getRoot().toPath().resolve("main.asm"), "#include \"missing.asm\"");
        REditor editor = editor(null);
        AtomicReference<Path> opened = openedFiles(editor);
        assertTrue(onEdt(() -> editor.openFile(source)));

        runOnEdt(() -> editor.openIncludeAt("#include \"".length()));

        assertNull(opened.get());
        String missing = files.getRoot().toPath().resolve("missing.asm").toString();
        assertEquals("File not found: " + missing, onEdt(editor.textPane()::getToolTipText));
    }

    @Test
    public void ctrlHoverMarksOnlyThePathThatWillOpen() throws Exception {
        Path directory = files.getRoot().toPath();
        Path first = Files.writeString(directory.resolve("first.inc"), "NOP");
        Files.writeString(directory.resolve("second.inc"), "HLT");
        String text = "include 'first.inc'\ninclude 'missing.inc'\ninclude 'second.inc'";
        Path source = Files.writeString(directory.resolve("main.asm"), text);
        REditor editor = editor(null);
        AtomicReference<Path> opened = openedFiles(editor);
        assertTrue(onEdt(() -> editor.openFile(source)));
        showInFrame(editor.getView());
        TextEditorPane pane = editor.textPane();
        int firstStart = text.indexOf("first.inc");
        int secondStart = text.indexOf("second.inc");
        Rectangle2D firstPoint = onEdt(() -> pane.modelToView2D(firstStart + 1));
        Rectangle2D missingPoint = onEdt(() -> pane.modelToView2D(text.indexOf("missing.inc") + 1));
        Rectangle2D secondPoint = onEdt(() -> pane.modelToView2D(secondStart + 1));

        runOnEdt(() -> {
            mouse(pane, MouseEvent.MOUSE_ENTERED, firstPoint, 0);
            assertEquals(0, pane.getHighlighter().getHighlights().length);
            controlKey(pane, KeyEvent.KEY_PRESSED);
            assertIncludeHighlight(pane, firstStart, "first.inc".length());

            mouse(pane, MouseEvent.MOUSE_MOVED, missingPoint, InputEvent.CTRL_DOWN_MASK);
            assertEquals(0, pane.getHighlighter().getHighlights().length);
            mouse(pane, MouseEvent.MOUSE_MOVED, secondPoint, InputEvent.CTRL_DOWN_MASK);
            assertIncludeHighlight(pane, secondStart, "second.inc".length());

            controlKey(pane, KeyEvent.KEY_RELEASED);
            assertEquals(0, pane.getHighlighter().getHighlights().length);
            assertEquals(Cursor.TEXT_CURSOR, pane.getCursor().getType());
            mouse(pane, MouseEvent.MOUSE_MOVED, firstPoint, InputEvent.CTRL_DOWN_MASK);
            assertIncludeHighlight(pane, firstStart, "first.inc".length());
            mouse(pane, MouseEvent.MOUSE_EXITED, firstPoint, InputEvent.CTRL_DOWN_MASK);
            assertEquals(0, pane.getHighlighter().getHighlights().length);

            mouse(pane, MouseEvent.MOUSE_CLICKED, firstPoint, InputEvent.CTRL_DOWN_MASK);
            assertEquals(first, opened.get());
        });
    }

    private REditor editor(Compiler compiler) {
        return onEdt(() -> compiler == null ? new REditor(dialogs) : new REditor(dialogs, compiler));
    }

    private AtomicReference<Path> openedFiles(REditor editor) {
        AtomicReference<Path> opened = new AtomicReference<>();
        runOnEdt(() -> editor.setOpenFileHandler(opened::set));
        return opened;
    }

    private int caretAfterSetPosition(REditor editor, int line, int column) {
        return onEdt(() -> {
            editor.setPosition(SourceCodePosition.of(line, column, "test.asm"));
            return editor.textPane().getCaretPosition();
        });
    }

    private float firstLineWidth(REditor editor, float fontSize) {
        return onEdt(() -> {
            editor.setFontSize(fontSize);
            TextEditorPane pane = editor.textPane();
            float width = 0;
            for (var token = pane.getTokenListForLine(0); token.isPaintable(); token = token.getNextToken()) {
                width += token.getWidth(pane, (x, offset) -> ((int) (x / 64) + 1) * 64, width);
            }
            return width;
        });
    }

    private void wheel(REditor editor, int modifiers, int rotation) {
        RTextScrollPane scroll = (RTextScrollPane) editor.getView();
        runOnEdt(() -> scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), modifiers, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation)));
    }

    private static void setLookAndFeel(LookAndFeel lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void mouse(TextEditorPane pane, int id, Rectangle2D position, int modifiers) {
        boolean click = id == MouseEvent.MOUSE_CLICKED;
        pane.dispatchEvent(new MouseEvent(pane, id, System.currentTimeMillis(), modifiers,
                (int) Math.ceil(position.getX()), (int) position.getCenterY(), click ? 1 : 0, false,
                click ? MouseEvent.BUTTON1 : MouseEvent.NOBUTTON));
    }

    private static void controlKey(TextEditorPane pane, int id) {
        int modifiers = id == KeyEvent.KEY_PRESSED ? InputEvent.CTRL_DOWN_MASK : 0;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(new KeyEvent(pane, id,
                System.currentTimeMillis(), modifiers, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED));
    }

    private static void assertIncludeHighlight(TextEditorPane pane, int start, int length) {
        Highlighter.Highlight[] highlights = pane.getHighlighter().getHighlights();
        assertEquals(1, highlights.length);
        assertEquals(start, highlights[0].getStartOffset());
        assertEquals(start + length, highlights[0].getEndOffset());
        assertEquals(Cursor.HAND_CURSOR, pane.getCursor().getType());
    }
}
