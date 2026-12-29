/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Image;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DisplayWindowTest {
    private static final String MONITOR = "/image ibm-5153-monitor.png";
    private static final String KEYBOARD_PICTURE = "/image keyboard.png";
    private static final String KEYBOARD_BUTTONS = "/row";
    private static final String TOOLBAR = "/toolbar";

    // Keys are paths of widgets, e.g. "/toolbar/toggle Keyboard"
    private final Map<String, Object> actions = new HashMap<>();
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, Boolean> visible = new HashMap<>();
    private final Map<String, String> pictures = new HashMap<>();
    private final List<Boolean> saved = new ArrayList<>();
    private XtKeyboardContext keyboard;

    @Before
    public void setUp() {
        keyboard = createNiceMock(XtKeyboardContext.class);
        expect(keyboard.getHostKeys()).andStubReturn(Set.of());
    }

    @Test
    public void artworkIsSwitchedInTheOpenWindow() {
        openWindow(false);
        assertArtwork(true);
        assertEquals(false, values.get(TOOLBAR + "/toggle No artwork"));

        toggle("No artwork", true);
        assertArtwork(false);
        toggle("No artwork", false);
        assertArtwork(true);
        assertEquals(List.of(true, false), saved);
    }

    @Test
    public void artworkIsHiddenAtFirstIfItIsSet() {
        openWindow(true);
        assertArtwork(false);
        assertEquals(true, values.get(TOOLBAR + "/toggle No artwork"));
        assertEquals(List.of(), saved);
    }

    @Test
    public void shownKeyboardIsReplacedAndItsKeysAreReleased() {
        keyboard.releaseKeys();
        expectLastCall().once();
        openWindow(false);
        assertKeyboards(false, false);

        toggle("Keyboard", true);
        assertKeyboards(true, false);
        toggle("No artwork", true);
        assertKeyboards(false, true);
        verify(keyboard);
    }

    @Test
    public void knobsAndSlidersShowTheSameLevels() {
        openWindow(false);
        for (String level : List.of("Contrast", "Brightness")) {
            String knob = MONITOR + "/slider " + level + " (drag or scroll)";
            String slider = TOOLBAR + "/slider " + level;
            assertEquals(50, values.get(knob));
            assertEquals(50, values.get(slider));

            ((IntConsumer) actions.get(knob)).accept(70);
            assertEquals(70, values.get(slider));
            ((IntConsumer) actions.get(slider)).accept(20);
            assertEquals(20, values.get(knob));
        }
    }

    private void openWindow(boolean noArtwork) {
        replay(keyboard);
        new DisplayWindow("PC display", widget(GUI.class, ""), new PcVideo(false, false), keyboard, noArtwork, saved::add);
    }

    @SuppressWarnings("unchecked")
    private void toggle(String name, boolean on) {
        ((Consumer<Boolean>) actions.get(TOOLBAR + "/toggle " + name)).accept(on);
    }

    private void assertArtwork(boolean shown) {
        assertEquals(shown ? "ibm-5153-monitor.png" : null, pictures.get(MONITOR));
        assertEquals(!shown, visible.get(TOOLBAR + "/slider Contrast"));
        assertEquals(!shown, visible.get(TOOLBAR + "/slider Brightness"));
    }

    private void assertKeyboards(boolean picture, boolean buttons) {
        assertEquals(picture, visible.get(KEYBOARD_PICTURE));
        assertEquals(buttons, visible.get(KEYBOARD_BUTTONS));
    }

    /**
     * @return widget which remembers its state and actions
     */
    @SuppressWarnings("unchecked")
    private <T> T widget(Class<T> type, String path) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
            Object first = (arguments == null) ? null : arguments[0];
            switch (method.getName()) {
                case "onChange":
                    actions.put(path, first);
                    break;
                case "on":
                case "value":
                    values.put(path, first);
                    break;
                case "visible":
                    visible.put(path, (Boolean) first);
                    break;
                case "noImage":
                    pictures.remove(path);
                    break;
                case "image":
                    if (type == Image.class) {
                        pictures.put(path, fileName((URL) first));
                    }
                    break;
            }
            Class<?> result = method.getReturnType();
            // Widgets return themselves from methods of the generic Widget
            if (result.isInstance(proxy)) {
                return proxy;
            }
            return result.isInterface() ? widget(result, path + childName(method.getName(), arguments)) : null;
        });
    }

    private static String childName(String method, Object[] arguments) {
        if (method.equals("window")) {
            return "";
        }
        String name = "/" + method;
        for (Object argument : (arguments == null) ? new Object[0] : arguments) {
            if (argument instanceof String) {
                return name + " " + argument;
            }
            if (argument instanceof URL) {
                return name + " " + fileName((URL) argument);
            }
        }
        return name;
    }

    private static String fileName(URL url) {
        return url.getPath().substring(url.getPath().lastIndexOf('/') + 1);
    }
}
