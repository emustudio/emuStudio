/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.EditorText;
import net.emustudio.application.ui.EditorText.Position;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Window;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EditorViewTest {
    private VirtualTerminal terminal;
    private PluginWindows windows;
    private Window window;
    private EditorText text;

    @Before
    public void setUp() throws Exception {
        terminal = new VirtualTerminal();
        windows = new PluginWindows(terminal.display);
        window = windows.window("Editor");
        text = ((AbstractContainer<?>) window).editor().getText();
    }

    @After
    public void tearDown() {
        windows.closeAll();
        terminal.display.stop();
    }

    @Test
    public void testTypedTextKeepsTabsAndIsDrawnInColumns() throws Exception {
        show();
        terminal.type("a:");
        terminal.press(KeyType.Tab);
        terminal.type("hlt");
        terminal.press(KeyType.Enter);
        terminal.press(KeyType.Tab);
        terminal.type("nop");

        terminal.awaitText("a:  hlt");
        terminal.awaitText("    nop");
        assertEquals("a:\thlt\n\tnop", text.getText().replace("\r\n", "\n"));
    }

    @Test
    public void testCaretKeepsItsColumnOverShortLines() throws Exception {
        text.load("\tabc\n\nabcdefgh");
        text.moveTo(new Position(0, 3), false);
        show();
        terminal.press(KeyType.ArrowDown);
        assertEquals(new Position(1, 0), text.getCaret());
        terminal.press(KeyType.ArrowDown);
        assertEquals(new Position(2, 6), text.getCaret());
        terminal.press(new KeyStroke(KeyType.ArrowUp, false, false, true));
        assertEquals(new Position(1, 0), text.getSelectionStart());
        assertEquals(new Position(2, 6), text.getSelectionEnd());
    }

    @Test
    public void testViewFollowsTheCaret() throws Exception {
        text.load(IntStream.range(0, 200).mapToObj(i -> "line" + i).collect(Collectors.joining("\n"))
                + "x".repeat(300) + "END");
        show();
        terminal.awaitText("line0");
        terminal.press(new KeyStroke(KeyType.End, true, false));
        terminal.awaitText("xEND");
        assertFalse(terminal.text().contains("line"));
        terminal.press(new KeyStroke(KeyType.Home, true, false));
        terminal.awaitText("line0");
    }

    @Test
    public void testCharactersWhichWouldBreakTheScreenAreReplaced() throws Exception {
        text.load("[\u001B\u0085\uFEFF\uD83D\uDE00\u0301]");
        show();
        terminal.awaitText("[?????]");
    }

    @Test
    public void testShortcutsWorkInTheEditorAndEscapeLeavesIt() throws Exception {
        AtomicInteger saved = new AtomicInteger();
        AtomicInteger pressed = new AtomicInteger();
        window.button("Save", saved::incrementAndGet).shortcut(Key.ctrl('S'));
        window.button("Other", pressed::incrementAndGet);
        show();
        terminal.type("s");
        terminal.press(new KeyStroke('s', true, false));
        assertEquals(1, saved.get());

        terminal.press(KeyType.Escape);
        assertTrue(window.isOpen());
        terminal.press(KeyType.Enter);
        assertEquals(2, saved.get());
        assertEquals(0, pressed.get());
        assertEquals("s", text.getText());
    }

    private void show() throws InterruptedException {
        window.show();
        terminal.awaitText("Editor"); // keys typed before the window opens are lost
    }
}
