/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class REditorTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testThemeSwitchChangesColorsAndKeepsZoomedFont() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel originalLook = UIManager.getLookAndFeel();
            try {
                FlatLightLaf.setup();
                RTextScrollPane view = (RTextScrollPane) new REditor(mock(Dialogs.class)).getView();
                RTextArea text = view.getTextArea();
                Font zoomed = text.getFont().deriveFont(20f);
                text.setFont(zoomed);
                Color lightBackground = text.getBackground();
                Font lineNumbers = view.getGutter().getLineNumberFont();

                FlatDarkLaf.setup();
                SwingUtilities.updateComponentTreeUI(view);

                assertEquals(zoomed, text.getFont());
                assertEquals(lineNumbers, view.getGutter().getLineNumberFont());
                assertNotEquals(lightBackground, text.getBackground());
            } finally {
                try {
                    UIManager.setLookAndFeel(originalLook);
                } catch (UnsupportedLookAndFeelException e) {
                    throw new AssertionError(e);
                }
            }
        });
    }

    @Test
    public void testTrailingTabsAreMeasuredInEveryZoom() {
        for (String text : List.of("\t", "\t\t", ";X\t")) {
            REditor editor = onEdt(() -> new REditor(mock(Dialogs.class),
                    CompilerStub.create(List.of(new Token(TokenType.COMMENT, 0, text)))));
            runOnEdt(() -> {
                editor.textPane().setText(text);
                for (int zoom : new int[]{100, 200}) {
                    editor.setZoom(zoom);
                    float width = 0;
                    for (var token = editor.textPane().getTokenListForLine(0); token.isPaintable(); token = token.getNextToken()) {
                        width += token.getWidth(editor.textPane(), (x, offset) -> ((int) (x / 64) + 1) * 64, width);
                    }
                    assertEquals(text.equals("\t\t") ? 128 : 64, width, 0.01f);
                }
            });
        }
    }

    @Test
    public void testCtrlMouseWheelZoomsWithinLimits() {
        REditor editor = onEdt(() -> new REditor(mock(Dialogs.class)));
        runOnEdt(() -> {
            RTextScrollPane view = (RTextScrollPane) editor.getView();
            wheel(view, InputEvent.CTRL_DOWN_MASK, -1);
            assertEquals(108, editor.getZoom());
            wheel(view, InputEvent.CTRL_DOWN_MASK, 1);
            assertEquals(100, editor.getZoom());
            wheel(view, 0, 1);
            assertEquals(100, editor.getZoom());

            editor.setZoom(1000);
            assertEquals(Editor.MAX_ZOOM, editor.getZoom());
            editor.setZoom(1);
            assertEquals(Editor.MIN_ZOOM, editor.getZoom());
        });
    }

    @Test
    public void testPositionCountsCodePointsAndStaysInTheText() {
        REditor editor = onEdt(() -> new REditor(mock(Dialogs.class)));
        runOnEdt(() -> {
            TextEditorPane text = editor.textPane();
            text.setText("a😀b\nbeta");
            editor.setPosition(1, 2);
            assertEquals(3, text.getCaretPosition());
            editor.setPosition(2, -1);
            assertEquals(5, text.getCaretPosition());
            editor.setPosition(1, 99);
            assertEquals(4, text.getCaretPosition());
        });
    }

    @Test
    public void testNewFileIsSavedToTheChosenPathAndThenWithoutAsking() throws Exception {
        Path file = folder.getRoot().toPath().resolve("program.asm");
        Dialogs dialogs = mock(Dialogs.class);
        when(dialogs.saveFile(any(), any(), any())).thenReturn(Optional.of(file), Optional.empty());
        REditor editor = onEdt(() -> new REditor(dialogs));

        runOnEdt(() -> {
            editor.textPane().setText("nop");
            assertTrue(editor.saveFile());
            assertEquals(Optional.of(file.toFile()), editor.getCurrentFile());
            editor.textPane().append(" hlt");
            assertTrue(editor.isDirty());
            assertTrue(editor.saveFile());
            assertFalse(editor.isDirty());
        });
        assertEquals("nop hlt", Files.readString(file));
    }

    private static void wheel(RTextScrollPane view, int modifiers, int rotation) {
        view.dispatchEvent(new MouseWheelEvent(view, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(), modifiers,
                10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation));
    }
}
