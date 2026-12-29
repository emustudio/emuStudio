/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Widget;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.MemoryImage;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Presses keys in a window whose widgets do nothing.
 */
public class MemoryWindowTest {
    private TableModel model;
    private KeyListener keys;
    private Table.CellAction onSelect;
    private String selected = "";
    private final Map<String, Runnable> buttons = new HashMap<>();
    private final Set<String> labels = new HashSet<>();
    private String pattern = "";
    private boolean toggled;
    private int romSaves;

    @Test
    public void testArrowsContinueInNextRowAndPage() {
        openWindow();

        select(0, 16);
        press(Key.Code.RIGHT);
        assertSelected("0010", 1, 1);
        press(Key.Code.LEFT);
        assertSelected("0000", 0, 16);

        select(15, 16);
        press(Key.Code.RIGHT);
        assertSelected("0100", 0, 1);
        press(Key.Code.LEFT);
        assertSelected("00F0", 15, 16);

        select(15, 5);
        press(Key.Code.DOWN);
        assertSelected("0100", 0, 5);
        press(Key.Code.UP);
        assertSelected("00F0", 15, 5);
    }

    @Test
    public void testFirstPageFollowsLastOne() {
        openWindow();

        select(0, 5);
        press(Key.Code.UP);
        assertSelected("FFF0", 15, 5);
        press(Key.Code.DOWN);
        assertSelected("0000", 0, 5);

        select(3, 7);
        press(Key.Code.PAGE_UP);
        assertSelected("FF30", 3, 7);
        press(Key.Code.PAGE_DOWN);
        assertSelected("0030", 3, 7);
    }

    @Test
    public void testSelectionStaysInSmallMemory() {
        openWindow(new MemoryContextImpl(0x118, 1, 0));

        select(3, 7);
        press(Key.Code.PAGE_DOWN);
        assertSelected("0110", 1, 8);

        select(1, 9);
        press(Key.Code.DOWN);
        assertSelected("0100", 0, 1);
    }

    @Test
    public void testRepeatedSearchGoesToNextMatch() {
        MemoryContextImpl memory = new MemoryContextImpl(1, 0);
        memory.write(0x12, (byte) 9);
        memory.write(0x34, (byte) 9);
        openWindow(memory);
        pattern = "9";

        select(1, 3);
        buttons.get("Find next").run();
        assertSelected("0010", 1, 3);
        assertTrue(labels.contains("Match 1 of 2 at 0012"));
        buttons.get("Find next").run();
        assertSelected("0030", 3, 5);
        assertTrue(labels.contains("Match 2 of 2 at 0034"));
        buttons.get("Find next").run();
        assertSelected("0010", 1, 3);
        buttons.get("Find previous").run();
        assertSelected("0030", 3, 5);
    }

    @Test
    public void testRomIsSavedOnRequest() {
        openWindow();

        buttons.get("ROM").run();
        assertEquals(0, romSaves);

        toggled = true;
        buttons.get("ROM").run();
        assertEquals(1, romSaves);
    }

    @Test
    public void testOtherKeysAreNotUsed() {
        openWindow();

        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.ESCAPE), KeyEvent.NO_CHARACTER, true)));
        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.RIGHT).withShift(), KeyEvent.NO_CHARACTER, true)));
        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.RIGHT), KeyEvent.NO_CHARACTER, false)));
    }

    private void openWindow() {
        openWindow(new MemoryContextImpl(1, 0));
    }

    private void openWindow(MemoryContextImpl memory) {
        new MemoryWindow("Memory", fake(ApplicationApi.class), memory, new MemoryImage(memory), Optional.empty(),
                () -> romSaves++);
    }

    private void select(int row, int column) {
        onSelect.accept(row, column);
    }

    private void press(Key.Code code) {
        assertTrue(keys.keyChanged(new KeyEvent(Key.of(code), KeyEvent.NO_CHARACTER, true)));
    }

    private void assertSelected(String rowTitle, int row, int column) {
        assertEquals(row + "," + column, selected);
        assertEquals(rowTitle, model.getCell(row, 0).getText());
    }

    private <T> T fake(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, this::call));
    }

    private Object call(Object proxy, Method method, Object[] arguments) {
        if (proxy instanceof Window && method.getName().equals("onKey")) {
            keys = (KeyListener) arguments[0];
        } else if (method.getName().equals("table")) {
            model = (TableModel) arguments[0];
        } else if (proxy instanceof Table && method.getName().equals("onSelect")) {
            onSelect = (Table.CellAction) arguments[0];
        } else if (proxy instanceof Table && method.getName().equals("select")) {
            selected = arguments[0] + "," + arguments[1];
        } else if (method.getName().equals("button")) {
            buttons.put((String) arguments[0], (Runnable) arguments[1]);
        } else if (proxy instanceof Label && method.getName().equals("text")) {
            labels.add((String) arguments[0]);
        } else if (proxy instanceof TextField && method.getName().equals("getText")) {
            return pattern;
        } else if (method.getName().equals("isOn")) {
            return toggled;
        }
        Class<?> result = method.getReturnType();
        if (result.isInstance(proxy) && proxy instanceof Widget) {
            return proxy;
        }
        if (result == long.class) {
            return 0L;
        }
        if (result == boolean.class) {
            return false;
        }
        if (result == Optional.class) {
            return Optional.empty();
        }
        return result.isInterface() ? fake(result) : null;
    }
}
