/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Widget;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.MemoryImage;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.junit.Assert.*;

/**
 * Presses keys in a window whose widgets do nothing.
 */
public class MemoryWindowTest {
    private TableModel model;
    private KeyListener keys;
    private Table.CellAction onSelect;
    private String selected = "";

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
    public void testOtherKeysAreNotUsed() {
        openWindow();

        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.ESCAPE), KeyEvent.NO_CHARACTER, true)));
        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.RIGHT).withShift(), KeyEvent.NO_CHARACTER, true)));
        assertFalse(keys.keyChanged(new KeyEvent(Key.of(Key.Code.RIGHT), KeyEvent.NO_CHARACTER, false)));
    }

    private void openWindow() {
        MemoryContextImpl memory = new MemoryContextImpl(1, 0);
        new MemoryWindow("Memory", fake(ApplicationApi.class), memory, new MemoryImage(memory), Optional.empty());
    }

    private void select(int row, int column) {
        onSelect.accept(row, column);
    }

    private void press(Key.Code code) {
        assertTrue(keys.keyChanged(new KeyEvent(Key.of(code), KeyEvent.NO_CHARACTER, true)));
    }

    private void assertSelected(String rowTitle, int row, int column) {
        assertEquals(row + "," + column, selected);
        assertEquals(rowTitle, model.getText(row, 0));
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
        return result.isInterface() ? fake(result) : null;
    }
}
