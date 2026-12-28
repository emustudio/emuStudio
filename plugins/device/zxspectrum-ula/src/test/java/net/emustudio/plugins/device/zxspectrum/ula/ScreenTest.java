/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import org.junit.Test;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.*;
import static net.emustudio.plugins.device.zxspectrum.ula.Screen.colour;
import static org.junit.Assert.*;

public class ScreenTest {
    private static final int BORDER = 16;
    private static final int BLACK = 0x000000;
    private static final int BLUE = 0x0000D8;
    private static final int RED = 0xD80000;
    private static final int GREEN = 0x00D800;
    private static final int WHITE = 0xD8D8D8;
    private static final int BRIGHT_GREEN = 0x00FF00;
    private static final int BRIGHT_YELLOW = 0xFFFF00;

    private BusStub bus;
    private Screen screen;
    private PixelScreenStub pixels;

    private void createScreen(ModelProfile profile, int borderSize) {
        bus = new BusStub(profile);
        screen = new Screen(bus, borderSize);
        pixels = new PixelScreenStub(screen.getWidth(), screen.getHeight());
        screen.attach(pixels);
        bus.addPassedCyclesListener(cycles -> screen.passedCycles(bus.frameCycle, cycles));
    }

    private int paper(int x, int y) {
        return pixels.pixel(BORDER + x, BORDER + y);
    }

    @Test
    public void testPaletteHas15Colours() {
        assertEquals(BLACK, colour(0, false));
        assertEquals(BLACK, colour(0, true));
        assertEquals(BLUE, colour(1, false));
        assertEquals(RED, colour(2, false));
        assertEquals(0xD800D8, colour(3, false));
        assertEquals(GREEN, colour(4, false));
        assertEquals(0x00D8D8, colour(5, false));
        assertEquals(0xD8D800, colour(6, false));
        assertEquals(WHITE, colour(7, false));
        assertEquals(BRIGHT_GREEN, colour(4, true));
        assertEquals(0xFFFFFF, colour(7, true));
    }

    @Test
    public void testPixelsHaveInkAndPaperOfTheirCharacter() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        bus.write(bitmapAddress(9, 1), 0b1000_0001);
        bus.write(attributeAddress(9, 1), 0b00_010_001); // paper red, ink blue

        screen.redraw();

        assertEquals(BLUE, paper(8, 9));
        assertEquals(RED, paper(9, 9));
        assertEquals(BLUE, paper(15, 9));
        assertEquals(RED, paper(8, 8));
        assertEquals(BLACK, paper(16, 9));
        assertEquals(BLACK, paper(0, 0));
    }

    @Test
    public void testBrightAppliesToInkAndPaper() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        bus.write(bitmapAddress(0, 0), 0b1000_0000);
        bus.write(attributeAddress(0, 0), 0b01_110_100); // bright, paper yellow, ink green

        screen.redraw();

        assertEquals(BRIGHT_GREEN, paper(0, 0));
        assertEquals(BRIGHT_YELLOW, paper(1, 0));
    }

    @Test
    public void testFlashSwapsInkAndPaperEvery16Frames() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        bus.write(bitmapAddress(0, 0), 0b1000_0000);
        bus.write(attributeAddress(0, 0), 0b10_010_001); // flash, paper red, ink blue
        bus.write(bitmapAddress(0, 1), 0b1000_0000);
        bus.write(attributeAddress(0, 1), 0b00_010_001);

        for (int frame = 0; frame < Screen.FLASH_FRAMES - 1; frame++) {
            screen.nextFrame();
        }
        screen.redraw();
        assertEquals(BLUE, paper(0, 0));

        screen.nextFrame();
        screen.redraw();
        assertTrue(screen.isFlashInverted());
        assertEquals(RED, paper(0, 0));
        assertEquals(BLUE, paper(1, 0));
        assertEquals(BLUE, paper(8, 0));

        for (int frame = 0; frame < Screen.FLASH_FRAMES; frame++) {
            screen.nextFrame();
        }
        screen.redraw();
        assertEquals(BLUE, paper(0, 0));
    }

    @Test
    public void testBorderSurroundsThePicture() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        screen.setBorder(0x1A); // only bits 0-2: red
        screen.redraw();

        assertEquals(256 + 2 * BORDER, screen.getWidth());
        assertEquals(192 + 2 * BORDER, screen.getHeight());
        assertEquals(RED, pixels.pixel(0, 0));
        assertEquals(RED, pixels.pixel(BORDER - 1, BORDER));
        assertEquals(BLACK, pixels.pixel(BORDER, BORDER));
        assertEquals(BLACK, pixels.pixel(BORDER + 255, BORDER + 191));
        assertEquals(RED, pixels.pixel(BORDER + 256, BORDER + 191));
        assertEquals(RED, pixels.pixel(screen.getWidth() - 1, screen.getHeight() - 1));
    }

    @Test
    public void testBorderIsLimitedByLinesOfTheModel() {
        createScreen(ZX_SPECTRUM_48K_NTSC, Screen.MAX_BORDER_SIZE);
        screen.redraw();

        assertEquals(256 + 2 * 48, screen.getWidth());
        assertEquals(40 + 192 + 32, screen.getHeight());
        assertEquals(WHITE, pixels.pixel(48, 39));
        assertEquals(BLACK, pixels.pixel(48, 40));
    }

    @Test
    public void testWholeFrameDrawsTheSamePictureInAllModels() {
        for (ModelProfile profile : ModelProfile.values()) {
            createScreen(profile, Screen.MAX_BORDER_SIZE);
            for (int i = 0; i < 0x1B00; i++) {
                bus.memory[0x4000 + i] = (byte) (i * 31);
            }
            for (int passed = 0; passed < profile.frameTstates; passed += 11) {
                bus.passCycles(11);
            }
            screen.show();
            int[] drawnByBeam = pixels.pixels;
            screen.redraw();

            assertArrayEquals(profile.displayName, pixels.pixels, drawnByBeam);
        }
    }

    @Test
    public void testChangesApplyFromThePositionOfTheBeam() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        int firstPixel = ZX_SPECTRUM_48K.firstPixelTstate;
        bus.passCycles(firstPixel);
        screen.setBorder(2);
        bus.write(attributeAddress(0, 0), 0b00_001_000);
        bus.passCycles(8); // draws two characters
        bus.write(attributeAddress(0, 0), 0b00_100_000);
        bus.write(attributeAddress(0, 2), 0b00_100_000);
        bus.passCycles(ZX_SPECTRUM_48K.lineTstates);
        screen.show();

        assertEquals(WHITE, pixels.pixel(BORDER - 1, BORDER));
        assertEquals(RED, pixels.pixel(BORDER + 256, BORDER));
        assertEquals(BLUE, paper(0, 0));
        assertEquals(GREEN, paper(16, 0));
        assertEquals(GREEN, paper(0, 1));
        assertEquals(RED, pixels.pixel(BORDER - 1, BORDER + 1));
    }

    @Test
    public void testBorderChangesInStepsOfTheModel() {
        assertEquals(8, borderStep(ZX_SPECTRUM_48K));
        assertEquals(8, borderStep(ZX_SPECTRUM_PLUS_3));
        assertEquals(2, borderStep(PENTAGON_128K));
    }

    /**
     * Changes the border in each cycle of one line, and returns the width of the first whole stripe.
     */
    private int borderStep(ModelProfile profile) {
        createScreen(profile, BORDER);
        int line = profile.linesBeforeScreen - 1;
        bus.passCycles(line * profile.lineTstates);
        for (int i = 0; i < 2 * profile.lineTstates; i++) {
            screen.setBorder(i & 7);
            bus.passCycles(1);
        }
        screen.show();
        int from = 1;
        while (pixels.pixel(from, BORDER - 1) == pixels.pixel(from - 1, BORDER - 1)) {
            from++;
        }
        int to = from + 1;
        while (to < screen.getWidth() && pixels.pixel(to, BORDER - 1) == pixels.pixel(from, BORDER - 1)) {
            to++;
        }
        return to - from;
    }

    @Test
    public void testSnowIsDrawnOnlyByTheBeam() {
        createScreen(ZX_SPECTRUM_48K, BORDER);
        bus.write(attributeAddress(0, 0), 0b00_001_000); // paper blue
        bus.snow.put(0, 0b1000_0000_00_100_010); // ink red, paper green
        bus.passCycles(ZX_SPECTRUM_48K.frameTstates);
        screen.show();
        assertEquals(RED, paper(0, 0));
        assertEquals(GREEN, paper(1, 0));

        screen.redraw();
        assertEquals(BLUE, paper(0, 0));
    }

    @Test
    public void testTimexModes() {
        createScreen(TIMEX_TC2048, 0);
        assertEquals(512, screen.getWidth());
        assertEquals(384, screen.getHeight());
        bus.write(0x4000, 0b1000_0000);
        bus.write(0x5800, 0b00_010_001); // paper red, ink blue
        bus.write(0x6000, 0b0000_0100); // as the attribute: paper black, ink green
        bus.write(0x7800, 0b00_111_000);

        assertPixels(0, BLUE, BLUE, RED);
        assertPixels(1, WHITE, WHITE, WHITE);
        assertPixels(2, GREEN, GREEN, BLACK);
        // 512 pixels, paper bright green, ink bright magenta; the right byte is 0b0000_0100
        assertPixels(6 | 4 << 3, 0xFF00FF, BRIGHT_GREEN, BRIGHT_GREEN);
        assertEquals(BRIGHT_GREEN, pixels.pixel(12, 0));
        assertEquals(0xFF00FF, pixels.pixel(13, 1));
    }

    private void assertPixels(int control, int... colours) {
        screen.setTimexControl(control);
        screen.redraw();
        for (int x = 0; x < colours.length; x++) {
            assertEquals("Mode " + control + ", x=" + x, colours[x], pixels.pixel(x, 0));
            assertEquals("Mode " + control + ", x=" + x, colours[x], pixels.pixel(x, 1));
        }
    }

    @Test
    public void testRecorderGetsEachFrameWithoutWidget() {
        createScreen(ZX_SPECTRUM_48K, 0);
        screen.attach(null);
        int[] frames = {0};
        screen.setRecorder(picture -> {
            assertEquals(256 * 192, picture.length);
            frames[0]++;
        });

        screen.nextFrame();
        screen.nextFrame();

        assertEquals(2, frames[0]);
        assertEquals(0, pixels.draws.get());
    }
}
