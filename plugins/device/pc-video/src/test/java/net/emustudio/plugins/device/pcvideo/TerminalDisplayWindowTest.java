/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextAttributes.Effect;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Window;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static net.emustudio.plugins.device.pcvideo.VideoTestMemory.videoMemory;
import static org.junit.Assert.*;

public class TerminalDisplayWindowTest {
    private static final int[] TEXT_80 = {113, 80, 90, 10, 31, 6, 25, 28, 2, 7};
    private static final int[] TEXT_40 = {56, 40, 45, 10, 31, 6, 25, 28, 2, 7};
    private static final int[] GRAPHICS = {56, 40, 45, 10, 127, 6, 100, 112, 2, 1};
    private static final int[] TEXT_100_ROWS = {113, 80, 90, 10, 127, 6, 100, 112, 2, 1};

    private final List<String> calls = new ArrayList<>(); // of both screens, without pixels
    private final byte[] vram = new byte[16_384];

    @Test
    public void textIsWrittenWithColorsAndCursor() {
        put(0, 'H', 0x1f);
        put(1, 'i', 0x1f);
        put(2, 0x03, 0x84); // heart, blinking red
        PcVideo video = video(false, 0xb8000);
        setMode(video, 0x29, TEXT_80);
        writeCrtc(video, 0x3d0, 10, 6);
        writeCrtc(video, 0x3d0, 11, 7);
        writeCrtc(video, 0x3d0, 15, 82);

        window(video).refresh();

        TextAttributes blueAndWhite = TextAttributes.DEFAULT.withForeground(0xffffffff).withBackground(0xff0000aa);
        TextAttributes blinkingRed = TextAttributes.DEFAULT.withForeground(0xffaa0000).withBackground(0xff000000)
                .withEffects(Effect.BLINK);
        assertTrue(calls.toString(), calls.contains("text.put 0 0 Hi " + blueAndWhite));
        assertTrue(calls.toString(), calls.contains("text.put 2 0 \u2665 " + blinkingRed));
        assertTrue(calls.toString(), calls.contains("text.cursor 2 1"));
    }

    @Test
    public void monochromeTextHasUnderlineAndHiddenCharacters() {
        put(0, 'U', 0x01);
        put(1, 'X', 0x00);
        PcVideo video = video(true, 0xb0000);
        video.write(0x3b8, 0x29);

        window(video).refresh();

        assertTrue(calls.toString(), calls.stream().anyMatch(call -> call.startsWith("text.put 0 0 U ")));
        assertFalse(calls.toString(), calls.stream().anyMatch(call -> call.contains("X")));
    }

    @Test
    public void screenIsReplacedWhenModeChanges() {
        PcVideo video = video(false, 0xb8000);
        setMode(video, 0x2d, TEXT_80);
        TerminalDisplayWindow window = window(video);
        window.refresh();
        assertEquals(List.of(), visibility());

        setMode(video, 0x2a, GRAPHICS);
        window.refresh();
        window.refresh();
        assertEquals(List.of("text.visible false", "pixels.visible true", "pixels.focus"), visibility());

        setMode(video, 0x28, TEXT_40);
        calls.clear();
        window.refresh();
        assertEquals(List.of("text.visible true", "pixels.visible false", "text.focus"), visibility());
        assertTrue(calls.toString(), calls.contains("text.resize 40 25"));
    }

    @Test
    public void textModeWithManyRowsIsGraphics() {
        PcVideo video = video(false, 0xb8000);
        setMode(video, 0x29, TEXT_80);
        assertTrue(video.isTextMode());

        setMode(video, 0x29, TEXT_100_ROWS);

        assertFalse(video.isTextMode());
    }

    @Test
    public void sizeChangedDuringRefreshDoesNotMakeEmptyScreen() throws Exception {
        PcVideo video = video(false, 0xb8000);
        setMode(video, 0x29, TEXT_80);
        TerminalDisplayWindow window = window(video);
        AtomicBoolean finished = new AtomicBoolean();
        Thread program = new Thread(() -> {
            while (!finished.get()) {
                for (int columns : new int[]{80, 0, 40, 0}) {
                    writeCrtc(video, 0x3d0, 1, columns);
                }
            }
        });
        program.start();
        try {
            for (int i = 0; i < 5000; i++) {
                window.refresh();
                assertFalse(calls.stream().anyMatch(call -> call.startsWith("text.resize 0")));
                calls.clear();
            }
        } finally {
            finished.set(true);
            program.join();
        }
    }

    private void put(int index, int character, int attribute) {
        vram[2 * index] = (byte) character;
        vram[2 * index + 1] = (byte) attribute;
    }

    private PcVideo video(boolean monochrome, int address) {
        PcVideo video = new PcVideo(monochrome, false);
        video.attach(videoMemory(address, vram));
        video.reset();
        return video;
    }

    private static void setMode(PcVideo video, int mode, int[] crtc) {
        for (int register = 0; register < crtc.length; register++) {
            writeCrtc(video, 0x3d0, register, crtc[register]);
        }
        video.write(0x3d8, mode);
    }

    private static void writeCrtc(PcVideo video, int basePort, int register, int value) {
        video.write(basePort + 4, register);
        video.write(basePort + 5, value);
    }

    private TerminalDisplayWindow window(PcVideo video) {
        TerminalDisplayWindow window = new TerminalDisplayWindow("PC display", widget(GUI.class, ""), video, null);
        calls.clear();
        return window;
    }

    private List<String> visibility() {
        List<String> result = new ArrayList<>(calls);
        result.removeIf(call -> !call.contains(".visible") && !call.contains(".focus"));
        return result;
    }

    /**
     * @return widget which writes down its calls
     */
    @SuppressWarnings("unchecked")
    private <T> T widget(Class<T> type, String name) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
            switch (method.getName()) {
                case "window":
                    return widget(Window.class, "window");
                case "textScreen":
                    return widget(TextScreen.class, "text");
                case "pixelScreen":
                    return widget(PixelScreen.class, "pixels");
            }
            StringBuilder call = new StringBuilder(name).append('.').append(method.getName());
            for (Object argument : (arguments == null || method.getName().equals("draw")) ? new Object[0] : arguments) {
                call.append(' ').append(argument);
            }
            calls.add(call.toString());
            return method.getReturnType().isInstance(proxy) ? proxy : null;
        });
    }
}
