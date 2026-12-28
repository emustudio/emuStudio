/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class KeyboardOverlayTest {
    private final KeyboardOverlay overlay = new KeyboardOverlay(new Keyboard(), KeyboardOverlay.DEFAULT_TRANSPARENCY);

    @Test
    public void testKeyboardFitsInEveryModelAndBorder() {
        for (ModelProfile profile : ModelProfile.values()) {
            for (int border = 0; border <= Screen.MAX_BORDER_SIZE; border += 16) {
                Screen screen = new Screen(new BusStub(profile), border);
                PixelScreenStub pixels = new PixelScreenStub(screen.getWidth(), screen.getHeight());
                screen.attach(pixels);
                screen.setOverlay(overlay);
                assertTrue(pixels.draws.get() > 0);
            }
        }
    }

    @Test
    public void testPictureIsVisibleThroughKeyboard() {
        int[] picture = new int[700 * 200];
        overlay.draw(picture, 700, 200);
        int onBlack = picture[199 * 700 - 350];
        picture = new int[700 * 200];
        Arrays.fill(picture, 0xFF0000);
        overlay.draw(picture, 700, 200);

        assertEquals("Left of the keyboard", 0xFF0000, picture[199 * 700]);
        int onRed = picture[199 * 700 - 350];
        assertEquals(onBlack & 0xFFFF, onRed & 0xFFFF);
        assertTrue(onRed > onBlack);
    }

    @Test
    public void testTransparencySetsHowMuchOfPictureIsVisible() {
        int previousRed = -1;
        for (int transparency : new int[]{0, 33, 80, KeyboardOverlay.MAX_TRANSPARENCY}) {
            KeyboardOverlay overlay = this.overlay.withTransparency(transparency);
            int[] onBlack = new int[700 * 200];
            int[] onRed = new int[700 * 200];
            Arrays.fill(onRed, 0xFF0000);
            overlay.draw(onBlack, 700, 200);
            overlay.draw(onRed, 700, 200);

            int inKeyboard = 190 * 700 - 350;
            int red = (onRed[inKeyboard] >> 16) - (onBlack[inKeyboard] >> 16);
            assertEquals(255 * transparency / 100.0, red, 1);
            assertTrue(red > previousRed);
            previousRed = red;
        }
    }

    @Test
    public void testRecordedFramesDoNotHaveKeyboard() {
        Screen screen = new Screen(new BusStub(ModelProfile.ZX_SPECTRUM_48K), 0);
        AtomicReference<int[]> frame = new AtomicReference<>();
        screen.setRecorder(pixels -> frame.set(pixels.clone()));
        screen.redraw();
        screen.nextFrame();
        int[] before = frame.get();

        screen.setOverlay(overlay);
        screen.nextFrame();

        assertArrayEquals(before, frame.get());
    }
}
