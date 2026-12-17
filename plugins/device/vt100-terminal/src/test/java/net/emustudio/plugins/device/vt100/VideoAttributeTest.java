/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import org.junit.Test;

import java.awt.*;
import java.util.List;

import static net.emustudio.plugins.device.vt100.VideoAttribute.*;
import static org.junit.Assert.*;

public class VideoAttributeTest {

    @Test
    public void defaultAttributeIsLightGrayOnBlack() {
        assertEquals(new Color(170, 170, 170), foregroundColor(DEFAULT));
        assertEquals(Color.BLACK, backgroundColor(DEFAULT));
    }

    @Test
    public void emptyOrZeroParameterRestoresDefault() {
        int styled = sgr(1, 31, 44);

        assertEquals(DEFAULT, selectGraphicRendition(styled, List.of()));
        assertEquals(DEFAULT, selectGraphicRendition(styled, List.of(0)));
    }

    @Test
    public void renditionParametersSetFlags() {
        int attribute = sgr(1, 2, 3, 4, 5, 7, 8, 9);

        assertTrue(has(attribute, BOLD));
        assertTrue(has(attribute, DIM));
        assertTrue(has(attribute, ITALIC));
        assertTrue(has(attribute, UNDERLINE));
        assertTrue(has(attribute, BLINK));
        assertTrue(has(attribute, INVERSE));
        assertTrue(has(attribute, HIDDEN));
        assertTrue(has(attribute, STRIKETHROUGH));
        assertTrue(has(sgr(6), BLINK));
    }

    @Test
    public void normalIntensityClearsBothBoldAndDim() {
        int attribute = sgr(1, 2, 4, 22);

        assertFalse(has(attribute, BOLD));
        assertFalse(has(attribute, DIM));
        assertTrue(has(attribute, UNDERLINE));
    }

    @Test
    public void negatingParametersClearOnlyTheirFlag() {
        assertEquals(UNDERLINE, flags(sgr(3, 4, 23)));
        assertEquals(ITALIC, flags(sgr(3, 4, 24)));
        assertEquals(ITALIC, flags(sgr(3, 5, 25)));
        assertEquals(ITALIC, flags(sgr(3, 7, 27)));
        assertEquals(ITALIC, flags(sgr(3, 8, 28)));
        assertEquals(ITALIC, flags(sgr(3, 9, 29)));
    }

    @Test
    public void standardColoursSelectFirstEightPaletteEntries() {
        int attribute = sgr(31, 42);

        assertEquals(new Color(170, 0, 0), foregroundColor(attribute));
        assertEquals(new Color(0, 170, 0), backgroundColor(attribute));
    }

    @Test
    public void brightColoursSelectSecondEightPaletteEntries() {
        int attribute = sgr(91, 102);

        assertEquals(new Color(255, 85, 85), foregroundColor(attribute));
        assertEquals(new Color(85, 255, 85), backgroundColor(attribute));
    }

    @Test
    public void defaultColourParametersRestoreDefaultColours() {
        assertEquals(DEFAULT, sgr(31, 42, 39, 49));
    }

    @Test
    public void indexedColoursSelectXtermColourCubeAndGrayRamp() {
        assertEquals(Color.BLACK, foregroundColor(sgr(38, 5, 16)));
        assertEquals(new Color(255, 0, 0), foregroundColor(sgr(38, 5, 196)));
        assertEquals(new Color(0, 0, 255), backgroundColor(sgr(48, 5, 21)));
        assertEquals(Color.WHITE, foregroundColor(sgr(38, 5, 231)));
        assertEquals(new Color(8, 8, 8), foregroundColor(sgr(38, 5, 232)));
        assertEquals(new Color(238, 238, 238), foregroundColor(sgr(38, 5, 255)));
    }

    @Test
    public void indexedColourOutsidePaletteIsSkipped() {
        int attribute = sgr(38, 5, 300, 4);

        assertEquals(foregroundColor(DEFAULT), foregroundColor(attribute));
        assertTrue(has(attribute, UNDERLINE));
    }

    @Test
    public void trueColourIsSkipped() {
        int attribute = sgr(38, 2, 255, 0, 0, 4);

        assertEquals(foregroundColor(DEFAULT), foregroundColor(attribute));
        assertTrue(has(attribute, UNDERLINE));
    }

    @Test
    public void boldBrightensOnlyStandardForegroundColours() {
        assertEquals(new Color(255, 85, 85), foregroundColor(sgr(1, 31)));
        assertEquals(new Color(255, 85, 85), foregroundColor(sgr(1, 91)));
        assertEquals(new Color(170, 0, 0), backgroundColor(sgr(1, 41)));
    }

    @Test
    public void dimHalvesForegroundColour() {
        assertEquals(new Color(85, 0, 0), foregroundColor(sgr(2, 31)));
    }

    @Test
    public void inverseSwapsForegroundAndBackground() {
        int attribute = sgr(7, 31, 44);

        assertEquals(new Color(0, 0, 170), foregroundColor(attribute));
        assertEquals(new Color(170, 0, 0), backgroundColor(attribute));
    }

    private static int sgr(Integer... params) {
        return selectGraphicRendition(DEFAULT, List.of(params));
    }

    private static int flags(int attribute) {
        return attribute & ~0xFFFF;
    }
}
