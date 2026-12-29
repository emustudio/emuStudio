/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Panel;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import org.easymock.EasyMock;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public class KeyboardViewTest {
    private static final List<Integer> ALL_KEYS = IntStream.rangeClosed(1, 83).boxed().collect(Collectors.toList());

    private final List<Integer> down = new ArrayList<>();
    private final List<Integer> up = new ArrayList<>();
    private Object pressedKeys;
    private XtKeyboardContext keyboard;

    @Before
    public void setUp() {
        keyboard = EasyMock.mock(XtKeyboardContext.class);
        keyboard.setOverlayKey(anyInt(), anyBoolean());
        expectLastCall().andAnswer(() -> (((boolean) getCurrentArgument(1)) ? down : up).add(getCurrentArgument(0)))
                .anyTimes();
        replay(keyboard);
    }

    @Test
    public void pictureHasEveryKeyOfTheXtOnce() {
        new KeyboardPicture(clickingUser(Panel.class), keyboard, 888);
        assertAllKeysWereTyped();
    }

    @Test
    public void pictureShowsKeysHeldOnTheHost() {
        KeyboardView picture = new KeyboardPicture(clickingUser(Panel.class), keyboard, 888);
        picture.showHostKeys(Set.of(30, 42, 54));
        assertEquals(Set.of("A", "Left Shift", "Right Shift"), pressedKeys);
        picture.showHostKeys(Set.of());
        assertEquals(Set.of(), pressedKeys);
    }

    @Test
    public void buttonsHaveEveryKeyOfTheXtOnce() {
        new KeyboardButtons(clickingUser(Panel.class), keyboard, () -> {
        });
        assertAllKeysWereTyped();
    }

    private void assertAllKeysWereTyped() {
        assertEquals(ALL_KEYS, down.stream().sorted().collect(Collectors.toList()));
        assertEquals(ALL_KEYS, up.stream().sorted().collect(Collectors.toList()));
    }

    /**
     * @return widget which presses and releases every key as soon as it is added
     */
    @SuppressWarnings("unchecked")
    private <T> T clickingUser(Class<T> widget) {
        return (T) Proxy.newProxyInstance(widget.getClassLoader(), new Class<?>[]{widget}, (proxy, method, arguments) -> {
            Object action = (arguments == null) ? null : arguments[arguments.length - 1];
            if (action instanceof Runnable) {
                ((Runnable) action).run();
            } else if (action instanceof Consumer) {
                ((Consumer<Boolean>) action).accept(true);
                ((Consumer<Boolean>) action).accept(false);
            }
            if (method.getName().equals("pressedKeys")) {
                pressedKeys = arguments[0];
            }
            Class<?> result = method.getReturnType();
            // Widgets return themselves from methods of the generic Widget
            return result.isInstance(proxy) ? proxy : result.isInterface() ? clickingUser(result) : null;
        });
    }
}
