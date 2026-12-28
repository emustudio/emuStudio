/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.zxspectrum.display;

import org.junit.Before;
import org.junit.Test;

import static net.emustudio.plugins.device.zxspectrum.display.Screen.attributeAddress;
import static net.emustudio.plugins.device.zxspectrum.display.Screen.bitmapAddress;
import static net.emustudio.plugins.device.zxspectrum.display.Screen.colour;
import static org.junit.Assert.*;

public class ScreenTest {
    private static final int BORDER = 4;
    private static final int BLACK = 0x000000;
    private static final int BLUE = 0x0000D8;
    private static final int RED = 0xD80000;
    private static final int WHITE = 0xD8D8D8;
    private static final int BRIGHT_GREEN = 0x00FF00;
    private static final int BRIGHT_YELLOW = 0xFFFF00;

    private MemoryStub memory;
    private Screen screen;
    private PixelScreenStub pixels;

    @Before
    public void setUp() {
        memory = new MemoryStub();
        screen = new Screen(memory, BORDER);
        pixels = new PixelScreenStub(screen.getWidth(), screen.getHeight());
        screen.attach(pixels);
    }

    private int paper(int x, int y) {
        return pixels.pixel(BORDER + x, BORDER + y);
    }

    @Test
    public void testBitmapLinesAreInterleaved() {
        assertEquals(0x4000, bitmapAddress(0, 0));
        assertEquals(0x401F, bitmapAddress(0, 31));
        assertEquals(0x4100, bitmapAddress(1, 0));
        assertEquals(0x4700, bitmapAddress(7, 0));
        assertEquals(0x4020, bitmapAddress(8, 0));
        assertEquals(0x40E0, bitmapAddress(56, 0));
        assertEquals(0x4800, bitmapAddress(64, 0));
        assertEquals(0x5000, bitmapAddress(128, 0));
        assertEquals(0x57FF, bitmapAddress(191, 31));
    }

    @Test
    public void testAttributesCoverCharactersOf8x8Pixels() {
        assertEquals(0x5800, attributeAddress(0, 0));
        assertEquals(0x5800, attributeAddress(7, 0));
        assertEquals(0x5821, attributeAddress(8, 1));
        assertEquals(0x5AFF, attributeAddress(191, 31));
    }

    @Test
    public void testPaletteHas15Colours() {
        assertEquals(BLACK, colour(0, false));
        assertEquals(BLACK, colour(0, true));
        assertEquals(BLUE, colour(1, false));
        assertEquals(RED, colour(2, false));
        assertEquals(0xD800D8, colour(3, false));
        assertEquals(0x00D800, colour(4, false));
        assertEquals(0x00D8D8, colour(5, false));
        assertEquals(0xD8D800, colour(6, false));
        assertEquals(WHITE, colour(7, false));
        assertEquals(BRIGHT_GREEN, colour(4, true));
        assertEquals(0xFFFFFF, colour(7, true));
    }

    @Test
    public void testPixelsHaveInkAndPaperOfTheirCharacter() {
        memory.write(bitmapAddress(9, 1), 0b1000_0001);
        memory.write(attributeAddress(9, 1), 0b00_010_001); // paper red, ink blue

        screen.redraw();

        assertEquals(BLUE, paper(8, 9));
        assertEquals(RED, paper(9, 9));
        assertEquals(BLUE, paper(15, 9));
        assertEquals(RED, paper(8, 8));
        assertEquals(BLACK, paper(16, 9));
        assertEquals(BLACK, paper(0, 0));
        assertEquals(0, memory.reads);
    }

    @Test
    public void testBrightAppliesToInkAndPaper() {
        memory.write(bitmapAddress(0, 0), 0b1000_0000);
        memory.write(attributeAddress(0, 0), 0b01_110_100); // bright, paper yellow, ink green

        screen.redraw();

        assertEquals(BRIGHT_GREEN, paper(0, 0));
        assertEquals(BRIGHT_YELLOW, paper(1, 0));
    }

    @Test
    public void testFlashSwapsInkAndPaperEvery16Frames() {
        memory.write(bitmapAddress(0, 0), 0b1000_0000);
        memory.write(attributeAddress(0, 0), 0b10_010_001); // flash, paper red, ink blue
        memory.write(bitmapAddress(0, 1), 0b1000_0000);
        memory.write(attributeAddress(0, 1), 0b00_010_001);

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

        screen.nextFrame();
        screen.reset();
        assertFalse(screen.isFlashInverted());
    }

    @Test
    public void testBorderSurroundsThePicture() {
        screen.setBorder(0x1A); // only bits 0-2: red
        screen.redraw();

        assertEquals(2, screen.getBorder());
        assertEquals(256 + 2 * BORDER, screen.getWidth());
        assertEquals(192 + 2 * BORDER, screen.getHeight());
        assertEquals(RED, pixels.pixel(0, 0));
        assertEquals(RED, pixels.pixel(BORDER - 1, BORDER));
        assertEquals(BLACK, pixels.pixel(BORDER, BORDER));
        assertEquals(BLACK, pixels.pixel(BORDER + 255, BORDER + 191));
        assertEquals(RED, pixels.pixel(BORDER + 256, BORDER + 191));
        assertEquals(RED, pixels.pixel(screen.getWidth() - 1, screen.getHeight() - 1));

        screen.reset();
        assertEquals(Screen.RESET_BORDER, screen.getBorder());
    }

    @Test
    public void testScreenWithoutBorder() {
        Screen noBorder = new Screen(memory, 0);
        memory.write(attributeAddress(0, 0), 0b00_111_000);

        int[] picture = noBorder.render();

        assertEquals(256 * 192, picture.length);
        assertEquals(WHITE, picture[0]);
    }

    @Test
    public void testNothingIsDrawnWithoutWidget() {
        screen.attach(null);
        screen.redraw();

        assertFalse(screen.isAttached());
        assertEquals(0, pixels.draws.get());
    }
}
