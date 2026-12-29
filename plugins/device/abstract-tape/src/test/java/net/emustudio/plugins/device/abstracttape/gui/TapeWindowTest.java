/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Widget;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

/**
 * Checks which buttons are enabled in a window whose widgets do nothing.
 */
public class TapeWindowTest {
    private static final Set<String> ALL = Set.of("Add", "Insert", "Remove", "Clear", "Load", "Save");

    private final Set<String> enabledButtons = new TreeSet<>();
    private final AbstractTapeContextImpl tape = new AbstractTapeContextImpl("Tape");

    @Test
    public void testReadOnlyTapeCanBeOnlySaved() {
        tape.setEditable(false);
        openWindow();
        assertEquals(Set.of("Save"), enabledButtons);
    }

    @Test
    public void testButtonsFollowEditableTape() {
        openWindow();
        assertEquals(ALL, enabledButtons);

        tape.setEditable(false);
        assertEquals(Set.of("Save"), enabledButtons);

        tape.setEditable(true);
        assertEquals(ALL, enabledButtons);
    }

    private void openWindow() {
        new TapeWindow(fake(ApplicationApi.class, ""), tape);
    }

    private <T> T fake(Class<T> type, String name) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> call(proxy, name, method, arguments)
        ));
    }

    private Object call(Object proxy, String name, Method method, Object[] arguments) {
        Class<?> result = method.getReturnType();
        if (result == Button.class && !(proxy instanceof Button)) {
            String button = (String) arguments[0];
            enabledButtons.add(button);
            return fake(Button.class, button);
        }
        if (proxy instanceof Button) {
            if (method.getName().equals("enabled")) {
                if ((boolean) arguments[0]) {
                    enabledButtons.add(name);
                } else {
                    enabledButtons.remove(name);
                }
            }
            return proxy;
        }
        if (result.isInstance(proxy) && proxy instanceof Widget) {
            return proxy;
        }
        return result.isInterface() ? fake(result, "") : null;
    }
}
