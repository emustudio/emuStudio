/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.application.ui.EditorText.Position;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EditorTextTest {
    private final EditorText text = new EditorText();

    @Test
    public void testLoadedTextIsNotChanged() {
        for (String content : new String[]{"", "\n", "\ta\r\nb\r\n", "a\rb", "\n\na\tb"}) {
            text.load(content);
            assertEquals(content, text.getText());
            assertFalse(text.isDirty());
        }
    }

    @Test
    public void testNewLinesUseTheSeparatorOfTheFile() {
        text.load("a\r\nb");
        text.insert("x\ny\rz");
        assertEquals("x\r\ny\r\nza\r\nb", text.getText());
        assertEquals(new Position(2, 1), text.getCaret());
    }

    @Test
    public void testTypedCharactersAreUndoneTogetherUntilTheCaretMoves() {
        type("ab");
        text.moveLeft(false);
        type("cd");
        assertEquals("acdb", text.getText());

        text.undo();
        assertEquals("ab", text.getText());
        text.undo();
        assertEquals("", text.getText());
        assertFalse(text.canUndo());
        assertFalse(text.isDirty());

        text.redo();
        text.redo();
        assertEquals("acdb", text.getText());
        assertFalse(text.canRedo());
    }

    @Test
    public void testUndoToTheSavedTextIsNotDirty() {
        type("ab");
        text.setSaved();
        type("c");
        assertTrue(text.isDirty());

        text.undo();
        assertEquals("ab", text.getText());
        assertFalse(text.isDirty());
        text.undo();
        assertTrue(text.isDirty());
        text.redo();
        assertFalse(text.isDirty());

        text.undo();
        type("ab");
        assertTrue(text.isDirty());
    }

    @Test
    public void testCutAndPasteOfMoreLines() {
        text.load("one\ntwo\nthree");
        text.moveTo(new Position(0, 1), false);
        text.moveTo(new Position(2, 2), true);
        text.cut();
        assertEquals("oree", text.getText());

        text.moveTo(new Position(0, 4), false);
        text.paste();
        text.paste();
        assertEquals("oreene\ntwo\nthne\ntwo\nth", text.getText());
        text.undo();
        assertEquals("oreene\ntwo\nth", text.getText());
        text.undo();
        text.undo();
        assertEquals("one\ntwo\nthree", text.getText());
    }

    @Test
    public void testDeletingJoinsLines() {
        text.load("a\nb\nc");
        text.backspace();
        assertFalse(text.isDirty());
        text.moveTo(new Position(1, 0), false);
        text.backspace();
        assertEquals("ab\nc", text.getText());
        assertEquals(new Position(0, 1), text.getCaret());
        text.moveTo(new Position(0, 2), false);
        text.delete();
        assertEquals("abc", text.getText());
        text.selectAll();
        text.delete();
        assertEquals("", text.getText());
    }

    @Test
    public void testCaretDoesNotSplitCharactersOfTwoChars() {
        text.load("\uD83D\uDE00x");
        text.moveRight(false);
        assertEquals(2, text.getCaret().getColumn());
        text.backspace();
        assertEquals("x", text.getText());
    }

    @Test
    public void testWordsAreSkippedAlsoOverLines() {
        text.load("mvi a, 5\nhlt");
        int[][] expected = {{0, 4}, {0, 7}, {0, 8}, {1, 0}, {1, 3}, {1, 3}};
        for (int[] position : expected) {
            text.moveWordRight(false);
            assertEquals(new Position(position[0], position[1]), text.getCaret());
        }
        text.moveWordLeft(false);
        text.moveWordLeft(false);
        text.moveWordLeft(true);
        assertEquals(new Position(0, 7), text.getCaret());
        assertEquals(new Position(0, 8), text.getSelectionEnd());
    }

    @Test
    public void testFindContinuesFromTheBeginning() {
        text.load("Loop: jmp loop\nloop");
        int[][] expected = {{0, 0}, {0, 10}, {1, 0}, {0, 0}};
        for (int[] position : expected) {
            assertTrue(text.find("LOOP"));
            assertEquals(new Position(position[0], position[1]), text.getSelectionStart());
        }
        assertFalse(text.find("lo.p"));
        assertFalse(text.find(""));
    }

    @Test
    public void testReplaceAllIsOneChange() {
        text.load("a.A\r\nba");
        assertEquals(3, text.replaceAll("a", "$1a"));
        assertEquals("$1a.$1a\r\nb$1a", text.getText());
        text.undo();
        assertEquals("a.A\r\nba", text.getText());
        assertEquals(0, text.replaceAll("x", "y"));
        assertFalse(text.canUndo());
    }

    private void type(String typed) {
        for (char c : typed.toCharArray()) {
            text.insert(Character.toString(c));
        }
    }
}
